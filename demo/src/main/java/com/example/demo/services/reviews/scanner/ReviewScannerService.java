package com.example.demo.services.reviews.scanner;

import com.example.demo.entity.Course;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewScan;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.ScanCategory;
import com.example.demo.entity.ScanVerdict;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.ReviewScanRepository;
import com.example.demo.services.reviews.events.ReviewApprovedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/**
 * SCRUM-299: ตรวจรีวิว pending ด้วย AI แล้วเปลี่ยนสถานะ
 * 1) อ่านรีวิว (tx สั้น, read-only)  2) เรียก AI นอก transaction  3) tx สั้นบันทึกผล
 * เปลี่ยนสถานะเฉพาะรีวิวที่ยัง pending (conditional update) — กันชนกับ Staff / ผู้เขียนแก้ไข
 */
@Slf4j
@Service
public class ReviewScannerService {

    public static final int MAX_SCAN_ATTEMPTS = 3;
    static final int MAX_MODERATION_REASON_LENGTH = 500;
    static final String EXHAUSTED_REASON =
            "AI Scanner ตรวจไม่สำเร็จ " + MAX_SCAN_ATTEMPTS + " ครั้ง (scanner_error) — รอ Staff ตรวจสอบ";

    public enum Outcome {
        APPROVED,
        FLAGGED,
        /** AI error — ยัง pending ให้ retry job ลองใหม่ */
        RETRY_LATER,
        /** AI error ครบ MAX_SCAN_ATTEMPTS — flagged */
        FLAGGED_SCANNER_ERROR,
        /** ไม่ได้ pending แล้ว / ไม่พบรีวิว — ไม่เปลี่ยนอะไร */
        SKIPPED
    }

    private record ScanInput(String courseName, String comment) {}

    private final ReviewRepository reviewRepository;
    private final ReviewScanRepository reviewScanRepository;
    private final TyphoonClient typhoonClient;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate readTx;
    private final TransactionTemplate writeTx;

    public ReviewScannerService(ReviewRepository reviewRepository,
                                ReviewScanRepository reviewScanRepository,
                                TyphoonClient typhoonClient,
                                ApplicationEventPublisher eventPublisher,
                                PlatformTransactionManager transactionManager) {
        this.reviewRepository = reviewRepository;
        this.reviewScanRepository = reviewScanRepository;
        this.typhoonClient = typhoonClient;
        this.eventPublisher = eventPublisher;
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
        this.writeTx = new TransactionTemplate(transactionManager);
    }

    /** เรียกจาก async thread / retry job — ไม่ throw ออกไป */
    public Outcome scan(Integer reviewId) {
        try {
            ScanInput input = readTx.execute(status -> loadPending(reviewId));
            if (input == null) {
                log.debug("review scan skipped reviewId={} (not pending)", reviewId);
                return Outcome.SKIPPED;
            }

            // ไม่มี transaction เปิดค้างระหว่างเรียก AI / comment ว่างผ่านเลยไม่ต้องเรียก AI
            ScanResult result = input.comment() == null
                    ? new ScanResult(ScanVerdict.pass, null, null, null, 0)
                    : typhoonClient.scan(reviewId, input.courseName(), input.comment());

            Outcome outcome = writeTx.execute(status -> saveResult(reviewId, result));
            log.info("review scan saved reviewId={} verdict={} outcome={}", reviewId, result.verdict(), outcome);
            return outcome;
        } catch (RuntimeException e) {
            // ห้าม log message (อาจมีข้อมูลรีวิว) — รีวิวยัง pending ให้ retry job เก็บ
            log.error("review scan failed reviewId={} error={}", reviewId, e.getClass().getSimpleName());
            return Outcome.RETRY_LATER;
        }
    }

    private ScanInput loadPending(Integer reviewId) {
        Review review = reviewRepository.findWithCourseById(reviewId).orElse(null);
        if (review == null || review.getStatus() != ReviewStatus.pending
                || review.getScanAttempts() >= MAX_SCAN_ATTEMPTS) {
            return null;
        }
        String comment = review.getComment() == null || review.getComment().isBlank() ? null : review.getComment();
        return new ScanInput(courseName(review.getCourse()), comment);
    }

    private Outcome saveResult(Integer reviewId, ScanResult result) {
        LocalDateTime now = LocalDateTime.now();
        ScanCategory category = result.category();
        Outcome outcome = Outcome.SKIPPED;

        switch (result.verdict()) {
            case pass -> outcome = reviewRepository.updateStatusIfCurrent(
                    reviewId, ReviewStatus.pending, ReviewStatus.approved, null, now) == 1
                    ? Outcome.APPROVED : Outcome.SKIPPED;
            case flag -> outcome = reviewRepository.updateStatusIfCurrent(
                    reviewId, ReviewStatus.pending, ReviewStatus.flagged, flagReason(result), now) == 1
                    ? Outcome.FLAGGED : Outcome.SKIPPED;
            case error -> {
                if (reviewRepository.incrementScanAttemptsIfCurrent(reviewId, ReviewStatus.pending, now) == 0) {
                    outcome = Outcome.SKIPPED;
                } else if (reviewRepository.flagIfScanAttemptsExhausted(reviewId, ReviewStatus.pending,
                        ReviewStatus.flagged, MAX_SCAN_ATTEMPTS, EXHAUSTED_REASON, now) == 1) {
                    // ครั้งสุดท้าย: error + scanner_error (CHECK ใน DB อนุญาตเฉพาะ verdict error)
                    category = ScanCategory.scanner_error;
                    outcome = Outcome.FLAGGED_SCANNER_ERROR;
                } else {
                    outcome = Outcome.RETRY_LATER;
                }
            }
        }

        // บันทึกประวัติทุกครั้ง ใน transaction เดียวกับการนับ scan_attempts
        ReviewScan scan = new ReviewScan();
        scan.setReviewId(reviewId);
        scan.setVerdict(result.verdict());
        scan.setCategory(category);
        scan.setReason(TyphoonClient.truncate(result.reason(), 300));
        scan.setModel(TyphoonClient.truncate(result.model(), 100));
        scan.setLatencyMs(result.latencyMs());
        reviewScanRepository.save(scan);

        if (outcome == Outcome.APPROVED) {
            // publish ใน tx → listener แบบ AFTER_COMMIT ทำงานหลัง commit
            eventPublisher.publishEvent(new ReviewApprovedEvent(reviewId));
        }
        return outcome;
    }

    private static String flagReason(ScanResult result) {
        String text = "AI Scanner: " + result.category()
                + (result.reason() == null ? "" : " — " + result.reason());
        return TyphoonClient.truncate(text, MAX_MODERATION_REASON_LENGTH);
    }

    // ส่งให้ AI แค่รหัส + ชื่อวิชา
    private static String courseName(Course course) {
        if (course == null) {
            return "";
        }
        String name = course.getNameTh() != null && !course.getNameTh().isBlank() ? course.getNameTh() : course.getNameEn();
        String code = course.getCourseCode() == null ? "" : course.getCourseCode();
        return name == null ? code : (code + " " + name).trim();
    }
}
