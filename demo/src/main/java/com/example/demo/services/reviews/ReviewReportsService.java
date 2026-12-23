package com.example.demo.services.reviews;

import com.example.demo.dtos.CreateReviewReportRequestDto;
import com.example.demo.dtos.ReviewReportDto;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewReport;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.exceptions.ReviewException;
import com.example.demo.repository.ReviewReportRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ReviewReportsService {

    private static final int MAX_REASON_CODE_LENGTH = 50;
    private static final int MAX_DETAILS_LENGTH = 2000;
    private static final Set<ReviewStatus> REPORTABLE_STATUSES =
            Set.of(ReviewStatus.approved, ReviewStatus.flagged);

    private final ReviewReportRepository reviewReportRepository;
    private final ReviewRepository reviewRepository;
    private final UserRepository userRepository;

    @Transactional
    public ReviewReportDto reportReview(String email, Integer reviewId, CreateReviewReportRequestDto request) {
        String reasonCode = normalizeReasonCode(request);
        String details = normalizeDetails(request);
        User reporter = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (reporter.getRole() != UserRole.student) {
            throw new ReviewException(HttpStatus.FORBIDDEN, ReviewException.FORBIDDEN,
                    "เฉพาะนักศึกษาเท่านั้นที่รายงานรีวิวได้");
        }
        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ReviewException(
                        HttpStatus.NOT_FOUND, ReviewException.REVIEW_NOT_FOUND, "ไม่พบรีวิว"));

        if (!REPORTABLE_STATUSES.contains(review.getStatus())) {
            throw new ReviewException(HttpStatus.CONFLICT, ReviewException.REVIEW_NOT_REPORTABLE,
                    "ไม่สามารถรายงานรีวิวที่อยู่ในสถานะ " + review.getStatus().name().toUpperCase(Locale.ROOT));
        }
        if (reviewReportRepository.existsByReview_ReviewIdAndReporter_Id(reviewId, reporter.getId())) {
            throw new ReviewException(HttpStatus.CONFLICT, ReviewException.ALREADY_REPORTED,
                    "คุณรายงานรีวิวนี้ไปแล้ว");
        }

        ReviewReport report = new ReviewReport();
        report.setReview(review);
        report.setReporter(reporter);
        report.setReasonCode(reasonCode);
        report.setDetails(details);
        report = reviewReportRepository.saveAndFlush(report);

        review.setStatus(ReviewStatus.flagged);
        reviewRepository.saveAndFlush(review);

        return new ReviewReportDto(
                report.getReportId(),
                review.getReviewId(),
                report.getReasonCode(),
                report.getDetails(),
                review.getStatus().name().toUpperCase(Locale.ROOT),
                report.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public List<ReviewReportDto> getReportsForStaff(String email, Integer reviewId) {
        userRepository.findByEmailIgnoreCase(email)
                .filter(user -> user.getRole() == UserRole.staff)
                .orElseThrow(() -> new ReviewException(
                        HttpStatus.FORBIDDEN, ReviewException.FORBIDDEN, "คุณไม่มีสิทธิ์เข้าถึงส่วนนี้"));
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ReviewException(
                        HttpStatus.NOT_FOUND, ReviewException.REVIEW_NOT_FOUND, "ไม่พบรีวิว"));
        ReviewStatus currentStatus = review.getStatus();

        return reviewReportRepository.findByReview_ReviewIdOrderByCreatedAtDesc(reviewId).stream()
                .map(report -> new ReviewReportDto(
                        report.getReportId(),
                        reviewId,
                        report.getReasonCode(),
                        report.getDetails(),
                        currentStatus.name().toUpperCase(Locale.ROOT),
                        report.getCreatedAt()))
                .toList();
    }

    private static String normalizeReasonCode(CreateReviewReportRequestDto request) {
        String reasonCode = request == null || request.reasonCode() == null
                ? ""
                : request.reasonCode().trim().toUpperCase(Locale.ROOT);
        if (reasonCode.isEmpty() || reasonCode.length() > MAX_REASON_CODE_LENGTH) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, ReviewException.INVALID_REPORT,
                    "กรุณาเลือกเหตุผลรายงานที่ถูกต้อง");
        }
        return reasonCode;
    }

    private static String normalizeDetails(CreateReviewReportRequestDto request) {
        String details = request == null || request.details() == null ? null : request.details().trim();
        if (details != null && details.isEmpty()) {
            details = null;
        }
        if (details != null && details.length() > MAX_DETAILS_LENGTH) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, ReviewException.INVALID_REPORT,
                    "รายละเอียดรายงานต้องไม่เกิน " + MAX_DETAILS_LENGTH + " ตัวอักษร");
        }
        if (request != null && request.reasonCode() != null
                && request.reasonCode().trim().equalsIgnoreCase("OTHER")
                && details == null) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, ReviewException.INVALID_REPORT,
                    "กรุณาระบุรายละเอียดเมื่อเลือกเหตุผลอื่นๆ");
        }
        return details;
    }
}
