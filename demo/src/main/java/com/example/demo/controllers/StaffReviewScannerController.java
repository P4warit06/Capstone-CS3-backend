package com.example.demo.controllers;

import com.example.demo.dtos.ReviewScannerStatusDto;
import com.example.demo.services.reviews.scanner.ReviewScannerStatusService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** SCRUM-295: Staff ตรวจว่า AI Scanner ยังทำงานอยู่ (ต้องเป็น STAFF ตาม SecurityConfig /v1/staff/**) */
@RestController
@RequestMapping("/v1/staff/review-scanner")
@RequiredArgsConstructor
public class StaffReviewScannerController {

    private final ReviewScannerStatusService reviewScannerStatusService;

    @GetMapping("/status")
    public ReviewScannerStatusDto status(@AuthenticationPrincipal Jwt token) {
        return reviewScannerStatusService.getStatus(token.getSubject());
    }
}
