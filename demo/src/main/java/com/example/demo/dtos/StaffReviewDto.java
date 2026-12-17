package com.example.demo.dtos;

import java.time.OffsetDateTime;

/** SCRUM-290: รีวิว 1 รายการฝั่ง Staff — moderated* เป็น null ถ้ายังไม่เคยถูกจัดการ */
public record StaffReviewDto(
        Integer id,
        String courseCode,
        String courseName,
        String authorDisplayName,
        Integer overallRating,
        Integer difficultyRating,
        Integer workloadRating,
        String comment,
        String status,
        Moderator moderatedBy,
        String moderationReason,
        OffsetDateTime moderatedAt,
        OffsetDateTime createdAt
) {
    public record Moderator(Integer id, String displayName) {}
}
