package com.example.demo.controllers;

import com.example.demo.dtos.CreateReviewReportRequestDto;
import com.example.demo.dtos.ReviewReportDto;
import com.example.demo.services.reviews.ReviewReportsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/reviews")
@RequiredArgsConstructor
public class ReviewReportsController {

    private final ReviewReportsService reviewReportsService;

    @PostMapping("/{reviewId}/reports")
    public ResponseEntity<ReviewReportDto> reportReview(
            @AuthenticationPrincipal Jwt token,
            @PathVariable Integer reviewId,
            @RequestBody CreateReviewReportRequestDto request) {
        ReviewReportDto report = reviewReportsService.reportReview(token.getSubject(), reviewId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(report);
    }
}
