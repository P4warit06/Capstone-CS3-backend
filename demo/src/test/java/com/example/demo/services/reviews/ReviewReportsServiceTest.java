package com.example.demo.services.reviews;

import com.example.demo.dtos.CreateReviewReportRequestDto;
import com.example.demo.dtos.ReviewReportDto;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewReport;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.exceptions.ReviewException;
import com.example.demo.repository.ReviewReportRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewReportsServiceTest {

    private static final String EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private ReviewReportRepository reviewReportRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private UserRepository userRepository;

    @InjectMocks private ReviewReportsService service;

    @Test
    void reportPersistsReasonAndFlagsReview() {
        User reporter = new User();
        reporter.setId(7);
        Review review = new Review();
        review.setReviewId(45);
        review.setStatus(ReviewStatus.approved);
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(reporter));
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review));
        when(reviewReportRepository.existsByReview_ReviewIdAndReporter_Id(45, 7)).thenReturn(false);
        when(reviewReportRepository.saveAndFlush(any(ReviewReport.class))).thenAnswer(invocation -> {
            ReviewReport report = invocation.getArgument(0);
            report.setReportId(12);
            report.setCreatedAt(LocalDateTime.of(2026, 12, 23, 15, 0));
            return report;
        });

        ReviewReportDto result = service.reportReview(
                EMAIL, 45, new CreateReviewReportRequestDto("  spam  ", "  fake review  "));

        assertEquals(12, result.reportId());
        assertEquals(45, result.reviewId());
        assertEquals("SPAM", result.reasonCode());
        assertEquals("fake review", result.details());
        assertEquals("FLAGGED", result.reviewStatus());
        assertEquals(ReviewStatus.flagged, review.getStatus());
        verify(reviewReportRepository).saveAndFlush(any(ReviewReport.class));
        verify(reviewRepository).saveAndFlush(review);
    }

    @Test
    void duplicateReportReturnsConflictWithoutChangingReview() {
        User reporter = new User();
        reporter.setId(7);
        Review review = new Review();
        review.setReviewId(45);
        review.setStatus(ReviewStatus.approved);
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(reporter));
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review));
        when(reviewReportRepository.existsByReview_ReviewIdAndReporter_Id(45, 7)).thenReturn(true);

        ReviewException exception = assertThrows(ReviewException.class,
                () -> service.reportReview(EMAIL, 45, new CreateReviewReportRequestDto("SPAM", null)));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals(ReviewException.ALREADY_REPORTED, exception.getCode());
        assertEquals(ReviewStatus.approved, review.getStatus());
        verify(reviewReportRepository, never()).saveAndFlush(any());
        verify(reviewRepository, never()).saveAndFlush(any());
    }

    @Test
    void otherReasonRequiresDetails() {
        ReviewException exception = assertThrows(ReviewException.class,
                () -> service.reportReview(EMAIL, 45, new CreateReviewReportRequestDto("OTHER", "  ")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals(ReviewException.INVALID_REPORT, exception.getCode());
    }
}
