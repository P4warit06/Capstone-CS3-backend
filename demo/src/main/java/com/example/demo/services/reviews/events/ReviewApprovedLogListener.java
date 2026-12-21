package com.example.demo.services.reviews.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** ยังไม่มีงานจริง — Sprint 4 จะเอา event นี้ไปให้แต้ม */
@Slf4j
@Component
public class ReviewApprovedLogListener {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onReviewApproved(ReviewApprovedEvent event) {
        log.debug("review approved reviewId={}", event.reviewId());
    }
}
