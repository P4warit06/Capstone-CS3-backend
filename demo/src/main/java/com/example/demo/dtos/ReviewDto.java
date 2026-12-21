package com.example.demo.dtos;

import java.time.LocalDateTime;

/** รีวิว 1 รายการ — ห้ามใส่ email / ชื่อจริง / studentId */
public record ReviewDto(
        Integer reviewId,
        String displayName,
        Integer overallRating,
        Integer difficultyRating,
        Integer workloadRating,
        String comment,
        boolean useDisplayName,
        LocalDateTime createdAt,
        // SCRUM-298: pending / approved / ... (ตัวเล็ก เหมือน MyReviewDto) — รายการฝั่ง Student เป็น approved เสมอ
        String status
) {}
