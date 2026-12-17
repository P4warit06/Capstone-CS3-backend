package com.example.demo.services.reviews;

import com.example.demo.dtos.ModerationReasonRequestDto;
import com.example.demo.dtos.PagedResponseDto;
import com.example.demo.dtos.StaffReviewDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.exceptions.StaffReviewException;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * SCRUM-290: Staff ซ่อน / ยกเลิกซ่อน / ลบรีวิว
 * ไม่แตะแต้มผู้เขียน (user_points / point_transactions) — ได้แต้มแล้วไม่หักคืน
 */
@Service
@RequiredArgsConstructor
public class StaffReviewsService {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_REASON_LENGTH = 500;

    private static final ZoneId BANGKOK = ZoneId.of("Asia/Bangkok");

    // status ที่ใช้ filter ได้ (PENDING ยังไม่ใช้จนกว่าจะมี AI Scanner)
    private static final Set<ReviewStatus> FILTERABLE =
            EnumSet.of(ReviewStatus.approved, ReviewStatus.flagged, ReviewStatus.hidden, ReviewStatus.deleted);

    private static final Set<ReviewStatus> HIDEABLE = EnumSet.of(ReviewStatus.approved, ReviewStatus.flagged);
    private static final Set<ReviewStatus> UNHIDEABLE = EnumSet.of(ReviewStatus.hidden);
    private static final Set<ReviewStatus> DELETABLE =
            EnumSet.of(ReviewStatus.approved, ReviewStatus.flagged, ReviewStatus.hidden);

    private final ReviewRepository reviewRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public PagedResponseDto<StaffReviewDto> getReviews(
            String email, String status, String courseCode, Integer page, Integer size) {
        findStaff(email);

        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : size;
        if (pageNumber < 0 || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new StaffReviewException(HttpStatus.BAD_REQUEST, StaffReviewException.INVALID_PAGINATION,
                    "page ต้องไม่ติดลบ และ size ต้องอยู่ระหว่าง 1-" + MAX_PAGE_SIZE);
        }

        ReviewStatus statusFilter = parseStatusFilter(status);
        String codeFilter = courseCode == null || courseCode.isBlank() ? null : courseCode.trim();
        Pageable pageable = PageRequest.of(pageNumber, pageSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("reviewId")));

        Page<Review> result;
        if (statusFilter != null && codeFilter != null) {
            result = reviewRepository.findByStatusAndCourse_CourseCode(statusFilter, codeFilter, pageable);
        } else if (statusFilter != null) {
            result = reviewRepository.findByStatus(statusFilter, pageable);
        } else if (codeFilter != null) {
            result = reviewRepository.findByCourse_CourseCode(codeFilter, pageable);
        } else {
            result = reviewRepository.findAllForStaff(pageable);
        }

        return new PagedResponseDto<>(
                result.getContent().stream().map(StaffReviewsService::toDto).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages());
    }

    @Transactional
    public StaffReviewDto hide(String email, Integer reviewId, ModerationReasonRequestDto request) {
        User staff = findStaff(email);
        String reason = requireReason(request);
        Review review = findReviewForUpdate(reviewId);
        requireState(review, HIDEABLE);
        moderate(review, ReviewStatus.hidden, staff, reason);
        return toDto(review);
    }

    /** กลับเป็น approved — บันทึกว่าใครยกเลิกซ่อน เหตุผลเดิมเก็บไว้ (ไม่มี body) */
    @Transactional
    public StaffReviewDto unhide(String email, Integer reviewId) {
        User staff = findStaff(email);
        Review review = findReviewForUpdate(reviewId);
        requireState(review, UNHIDEABLE);
        moderate(review, ReviewStatus.approved, staff, review.getModerationReason());
        return toDto(review);
    }

    /** soft delete — ไม่ลบ row */
    @Transactional
    public StaffReviewDto delete(String email, Integer reviewId, ModerationReasonRequestDto request) {
        User staff = findStaff(email);
        String reason = requireReason(request);
        Review review = findReviewForUpdate(reviewId);
        requireState(review, DELETABLE);
        moderate(review, ReviewStatus.deleted, staff, reason);
        return toDto(review);
    }

    private void moderate(Review review, ReviewStatus newStatus, User staff, String reason) {
        review.setStatus(newStatus);
        review.setModeratedBy(staff);
        review.setModerationReason(reason);
        review.setModeratedAt(LocalDateTime.now(BANGKOK));
        reviewRepository.saveAndFlush(review);
    }

    // SecurityConfig กัน /v1/staff/** ไว้แล้ว เช็คซ้ำจาก DB เผื่อ role ใน token ไม่ตรงกับปัจจุบัน
    private User findStaff(String email) {
        return userRepository.findByEmailIgnoreCase(email)
                .filter(user -> user.getRole() == UserRole.staff)
                .orElseThrow(() -> new StaffReviewException(HttpStatus.FORBIDDEN, StaffReviewException.FORBIDDEN,
                        "คุณไม่มีสิทธิ์เข้าถึงส่วนนี้"));
    }

    private Review findReviewForUpdate(Integer reviewId) {
        return reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new StaffReviewException(HttpStatus.NOT_FOUND,
                        StaffReviewException.REVIEW_NOT_FOUND, "ไม่พบรีวิว"));
    }

    private static void requireState(Review review, Set<ReviewStatus> allowedFrom) {
        if (!allowedFrom.contains(review.getStatus())) {
            throw new StaffReviewException(HttpStatus.CONFLICT, StaffReviewException.INVALID_REVIEW_STATE,
                    "ไม่สามารถทำรายการนี้ได้ เนื่องจากรีวิวอยู่ในสถานะ " + toApiStatus(review.getStatus()));
        }
    }

    private static String requireReason(ModerationReasonRequestDto request) {
        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (reason.isEmpty() || reason.length() > MAX_REASON_LENGTH) {
            throw new StaffReviewException(HttpStatus.BAD_REQUEST, StaffReviewException.REASON_REQUIRED,
                    "กรุณาระบุเหตุผล");
        }
        return reason;
    }

    private static ReviewStatus parseStatusFilter(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            ReviewStatus parsed = ReviewStatus.valueOf(status.trim().toLowerCase(Locale.ROOT));
            if (FILTERABLE.contains(parsed)) {
                return parsed;
            }
        } catch (IllegalArgumentException ignored) {
            // ตกไป throw ด้านล่าง
        }
        throw new StaffReviewException(HttpStatus.BAD_REQUEST, StaffReviewException.INVALID_STATUS_FILTER,
                "สถานะไม่ถูกต้อง");
    }

    // DB เก็บตัวเล็ก (approved) — API ส่งตัวใหญ่ (APPROVED)
    static String toApiStatus(ReviewStatus status) {
        return status.name().toUpperCase(Locale.ROOT);
    }

    static StaffReviewDto toDto(Review review) {
        Course course = review.getCourse();
        User author = review.getUser();
        User moderator = review.getModeratedBy();
        return new StaffReviewDto(
                review.getReviewId(),
                course == null ? null : course.getCourseCode(),
                course == null ? null : course.getNameEn(),
                author == null ? null : author.getDisplayName(),
                review.getOverallRating(),
                review.getDifficultyRating(),
                review.getWorkloadRating(),
                review.getComment(),
                toApiStatus(review.getStatus()),
                moderator == null ? null : new StaffReviewDto.Moderator(moderator.getId(), moderator.getDisplayName()),
                review.getModerationReason(),
                toOffset(review.getModeratedAt()),
                toOffset(review.getCreatedAt()));
    }

    private static OffsetDateTime toOffset(LocalDateTime time) {
        return time == null ? null : time.atZone(BANGKOK).toOffsetDateTime();
    }
}
