package com.example.demo.services.reviews.scanner;

import com.example.demo.entity.ReviewStatus;
import com.example.demo.repository.ReviewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * SCRUM-299: เก็บตกรีวิวที่ค้าง pending (AI error / queue เต็ม / แอป restart ก่อนตรวจ)
 * ทุก 5 นาที หยิบรีวิว pending ที่ไม่มีความเคลื่อนไหวเกิน 2 นาที และตรวจไม่ถึง 3 ครั้ง ครั้งละไม่เกิน 20 รายการ
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "review-scanner.retry.enabled", havingValue = "true", matchIfMissing = true)
public class ReviewScanRetryJob {

    static final Duration MIN_IDLE = Duration.ofMinutes(2);
    static final int BATCH_SIZE = 20;

    private final ReviewRepository reviewRepository;
    private final ReviewScannerService reviewScannerService;

    // fixedDelay: รอบใหม่เริ่มหลังรอบเก่าจบ ไม่ซ้อนกัน
    @Scheduled(fixedDelayString = "${review-scanner.retry.fixed-delay:PT5M}",
            initialDelayString = "${review-scanner.retry.initial-delay:PT1M}")
    public void retryPendingScans() {
        try {
            List<Integer> reviewIds = reviewRepository.findScanRetryCandidates(
                    ReviewStatus.pending,
                    LocalDateTime.now().minus(MIN_IDLE),
                    ReviewScannerService.MAX_SCAN_ATTEMPTS,
                    PageRequest.of(0, BATCH_SIZE));
            if (reviewIds.isEmpty()) {
                return;
            }
            log.info("review scan retry: {} pending review(s)", reviewIds.size());
            // ทีละรายการ — scan() ไม่ throw และมี timeout ของ HTTP คุมเวลาแล้ว
            reviewIds.forEach(reviewScannerService::scan);
        } catch (RuntimeException e) {
            log.error("review scan retry job failed error={}", e.getClass().getSimpleName());
        }
    }
}
