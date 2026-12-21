package com.example.demo.controllers;

import com.example.demo.dtos.ModerationReasonRequestDto;
import com.example.demo.dtos.PagedResponseDto;
import com.example.demo.dtos.StaffReviewDto;
import com.example.demo.services.reviews.StaffReviewsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/staff/reviews")
@RequiredArgsConstructor
public class StaffReviewsController {

    private final StaffReviewsService staffReviewsService;

    @GetMapping
    public PagedResponseDto<StaffReviewDto> getReviews(
            @AuthenticationPrincipal Jwt token,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String courseCode,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return staffReviewsService.getReviews(token.getSubject(), status, courseCode, page, size);
    }

    @PatchMapping("/{id}/hide")
    public StaffReviewDto hide(
            @AuthenticationPrincipal Jwt token,
            @PathVariable Integer id,
            @RequestBody(required = false) ModerationReasonRequestDto request) {
        return staffReviewsService.hide(token.getSubject(), id, request);
    }

    @PatchMapping("/{id}/unhide")
    public StaffReviewDto unhide(@AuthenticationPrincipal Jwt token, @PathVariable Integer id) {
        return staffReviewsService.unhide(token.getSubject(), id);
    }

    // SCRUM-295: ยืนยันรีวิวที่ AI flag / ค้าง pending
    @PatchMapping("/{id}/approve")
    public StaffReviewDto approve(@AuthenticationPrincipal Jwt token, @PathVariable Integer id) {
        return staffReviewsService.approve(token.getSubject(), id);
    }

    @DeleteMapping("/{id}")
    public StaffReviewDto delete(
            @AuthenticationPrincipal Jwt token,
            @PathVariable Integer id,
            @RequestBody(required = false) ModerationReasonRequestDto request) {
        return staffReviewsService.delete(token.getSubject(), id, request);
    }
}
