package com.example.demo.entity;

import java.util.List;

// Lowercase on purpose: values must match the PostgreSQL enum "review_status" exactly
public enum ReviewStatus {
    pending,
    approved,
    flagged,
    hidden,
    deleted;

    /** Reviews included in course ratings and counts until staff moderation hides or deletes them. */
    public static final List<ReviewStatus> STATUSES_COUNTED_IN_COURSE_STATS = List.of(approved, flagged);
}
