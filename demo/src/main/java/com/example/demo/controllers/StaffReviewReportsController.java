package com.example.demo.controllers;

import com.example.demo.dtos.ReviewReportDto;
import com.example.demo.services.reviews.ReviewReportsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/v1/staff/reviews")
@RequiredArgsConstructor
public class StaffReviewReportsController {

    private final ReviewReportsService reviewReportsService;

    @GetMapping("/{reviewId}/reports")
    public List<ReviewReportDto> getReviewReports(
            @AuthenticationPrincipal Jwt token,
            @PathVariable Integer reviewId) {
        return reviewReportsService.getReportsForStaff(token.getSubject(), reviewId);
    }
}
