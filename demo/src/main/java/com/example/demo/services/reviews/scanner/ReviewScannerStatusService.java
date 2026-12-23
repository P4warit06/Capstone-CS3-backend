package com.example.demo.services.reviews.scanner;

import com.example.demo.config.TyphoonProperties;
import com.example.demo.dtos.ReviewScannerStatusDto;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.ScanVerdict;
import com.example.demo.entity.UserRole;
import com.example.demo.exceptions.StaffReviewException;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.ReviewScanRepository;
import com.example.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.TreeMap;

/**
 * SCRUM-295: Staff ดูว่า AI Scanner ยังทำงานอยู่ไหม — อ่านจาก review_scans + reviews (ไม่เรียก Typhoon)
 * ไม่ใส่ใน /actuator/health: health เปิด public และ Typhoon ล่มไม่ควรทำให้ทั้งแอปถูกมองว่า DOWN
 */
@Service
@RequiredArgsConstructor
public class ReviewScannerStatusService {

    public enum State { OK, DEGRADED, DOWN, NOT_CONFIGURED }

    static final Duration WINDOW = Duration.ofHours(1);
    /** retry job วิ่งทุก 5 นาที — ค้างเกิน 15 นาที = retry ไม่สำเร็จมาแล้วอย่างน้อย 2 รอบ */
    static final Duration STUCK_AFTER = Duration.ofMinutes(15);
    static final Duration SLOW_AFTER = Duration.ofMinutes(5);

    private final ReviewRepository reviewRepository;
    private final ReviewScanRepository reviewScanRepository;
    private final UserRepository userRepository;
    private final TyphoonProperties typhoonProperties;

    @Transactional(readOnly = true)
    public ReviewScannerStatusDto getStatus(String email) {
        requireStaff(email);

        // เวลาใน DB เขียนด้วย LocalDateTime.now() ของ JVM จึงเทียบด้วย zone เดียวกัน
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime since = now.minus(WINDOW);

        LocalDateTime lastSuccessAt = reviewScanRepository.findLastSuccessAt(ScanVerdict.error);
        LocalDateTime lastErrorAt = reviewScanRepository.findLastErrorAt(ScanVerdict.error);

        long pass = 0;
        long flag = 0;
        long error = 0;
        for (ReviewScanRepository.VerdictCountView row : reviewScanRepository.countByVerdictSince(since)) {
            long total = row.getTotal() == null ? 0 : row.getTotal();
            switch (row.getVerdict()) {
                case pass -> pass = total;
                case flag -> flag = total;
                case error -> error = total;
            }
        }

        Map<String, Long> errorsByCode = new TreeMap<>();
        for (ReviewScanRepository.ErrorCountView row
                : reviewScanRepository.countErrorsByCodeSince(ScanVerdict.error, since)) {
            String code = row.getCode() == null ? "UNKNOWN" : row.getCode();
            errorsByCode.merge(code, row.getTotal() == null ? 0 : row.getTotal(), Long::sum);
        }

        ReviewRepository.PendingBacklogView backlog = reviewRepository.getPendingBacklog(ReviewStatus.pending);
        long pendingCount = backlog == null || backlog.getPendingCount() == null ? 0 : backlog.getPendingCount();
        LocalDateTime oldestPendingAt = backlog == null ? null : backlog.getOldestCreatedAt();
        Long oldestPendingMinutes = oldestPendingAt == null
                ? null
                : Math.max(0, Duration.between(oldestPendingAt, now).toMinutes());

        State state = decideState(typhoonProperties.isConfigured(), now, lastSuccessAt, lastErrorAt,
                error, pendingCount, oldestPendingAt);

        return new ReviewScannerStatusDto(
                state.name(),
                typhoonProperties.isConfigured(),
                typhoonProperties.model(),
                toOffset(lastSuccessAt),
                toOffset(lastErrorAt),
                new ReviewScannerStatusDto.ScanCounts(pass, flag, error),
                errorsByCode,
                pendingCount,
                oldestPendingMinutes,
                toOffset(now));
    }

    /**
     * NOT_CONFIGURED: ไม่มี key
     * DOWN: ใน 15 นาทีที่ผ่านมา Typhoon ไม่ตอบสำเร็จเลย และ (มี error เกิดขึ้น หรือมีรีวิวค้าง pending เกิน 15 นาที)
     * DEGRADED: มี error ใน 1 ชั่วโมง หรือมีรีวิวค้าง pending เกิน 5 นาที
     * OK: นอกนั้น (รวมกรณีไม่มีรีวิวเข้ามาเลย)
     */
    static State decideState(boolean configured, LocalDateTime now, LocalDateTime lastSuccessAt,
                             LocalDateTime lastErrorAt, long errorsLastHour,
                             long pendingCount, LocalDateTime oldestPendingAt) {
        if (!configured) {
            return State.NOT_CONFIGURED;
        }
        LocalDateTime stuckCutoff = now.minus(STUCK_AFTER);
        boolean hasBacklog = pendingCount > 0 && oldestPendingAt != null;
        boolean noRecentSuccess = lastSuccessAt == null || lastSuccessAt.isBefore(stuckCutoff);
        boolean recentError = lastErrorAt != null && !lastErrorAt.isBefore(stuckCutoff);
        boolean stuck = hasBacklog && oldestPendingAt.isBefore(stuckCutoff);
        if (noRecentSuccess && (recentError || stuck)) {
            return State.DOWN;
        }
        boolean slow = hasBacklog && oldestPendingAt.isBefore(now.minus(SLOW_AFTER));
        if (errorsLastHour > 0 || slow) {
            return State.DEGRADED;
        }
        return State.OK;
    }

    // SecurityConfig กัน /v1/staff/** แล้ว — เช็คซ้ำจาก DB เหมือน StaffReviewsService
    private void requireStaff(String email) {
        userRepository.findByEmailIgnoreCase(email)
                .filter(user -> user.getRole() == UserRole.staff)
                .orElseThrow(() -> new StaffReviewException(HttpStatus.FORBIDDEN, StaffReviewException.FORBIDDEN,
                        "คุณไม่มีสิทธิ์เข้าถึงส่วนนี้"));
    }

    private static OffsetDateTime toOffset(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    }
}
