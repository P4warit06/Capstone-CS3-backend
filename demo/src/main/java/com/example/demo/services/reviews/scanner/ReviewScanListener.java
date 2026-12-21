package com.example.demo.services.reviews.scanner;

import com.example.demo.services.reviews.events.ReviewSubmittedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * SCRUM-298: ตรวจรีวิวใหม่หลัง commit แล้วเท่านั้น (rollback = ไม่ตรวจ) บน thread pool แยก
 * POST ไม่ต้องรอ AI — ถ้า queue เต็ม งานถูกทิ้ง แล้ว retry job มาเก็บตกภายหลัง
 */
@Component
@RequiredArgsConstructor
public class ReviewScanListener {

    private final ReviewScannerService reviewScannerService;

    @Async("reviewScannerExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReviewSubmitted(ReviewSubmittedEvent event) {
        reviewScannerService.scan(event.reviewId());
    }
}
