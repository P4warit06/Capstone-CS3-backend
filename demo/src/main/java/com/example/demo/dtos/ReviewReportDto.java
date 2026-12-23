package com.example.demo.dtos;

import java.time.LocalDateTime;

public record ReviewReportDto(
        Integer reportId,
        Integer reviewId,
        String reasonCode,
        String details,
        String reviewStatus,
        LocalDateTime createdAt
) {}
