package com.example.demo.services.reviews;

import com.example.demo.dtos.CourseReviewsResponseDto;
import com.example.demo.dtos.CreateReviewRequestDto;
import com.example.demo.dtos.MyReviewDto;
import com.example.demo.dtos.MyReviewStatusDto;
import com.example.demo.dtos.PagedResponseDto;
import com.example.demo.dtos.ReviewDto;
import com.example.demo.dtos.ReviewSummaryDto;
import com.example.demo.dtos.ReviewableCourseDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.RegistrarEnrollment;
import com.example.demo.entity.Review;
import com.example.demo.entity.RegistrarStudent;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.exceptions.CourseNotFoundException;
import com.example.demo.exceptions.ReviewException;
import com.example.demo.repository.CourseRepository;
import com.example.demo.repository.RegistrarEnrollmentRepository;
import com.example.demo.repository.RegistrarStudentRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import com.example.demo.services.reviews.events.ReviewApprovedEvent;
import com.example.demo.services.reviews.events.ReviewSubmittedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReviewsService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_COMMENT_LENGTH = 2000;
    private static final List<ReviewStatus> STUDENT_DISPLAY_STATUSES =
            List.of(ReviewStatus.approved, ReviewStatus.flagged);

    private final ReviewRepository reviewRepository;
    private final CourseRepository courseRepository;
    private final UserRepository userRepository;
    private final RegistrarStudentRepository registrarStudentRepository;
    private final RegistrarEnrollmentRepository registrarEnrollmentRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public CourseReviewsResponseDto getCourseReviews(String courseCode, int page, int size, String sort) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page ต้องไม่ติดลบ");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size ต้องอยู่ระหว่าง 1-" + MAX_PAGE_SIZE);
        }
        Sort sorting = toSort(sort);

        Course course = findCourse(courseCode);
        Integer courseId = course.getCourseId();

        Page<Review> reviewPage = reviewRepository.findByCourse_CourseIdAndStatusIn(
                courseId, STUDENT_DISPLAY_STATUSES, PageRequest.of(page, size, sorting));

        PagedResponseDto<ReviewDto> reviews = new PagedResponseDto<>(
                reviewPage.getContent().stream().map(ReviewsService::toDto).toList(),
                reviewPage.getNumber(),
                reviewPage.getSize(),
                reviewPage.getTotalElements(),
                reviewPage.getTotalPages()
        );
        return new CourseReviewsResponseDto(buildSummary(courseId), reviews);
    }

    /**
     * SCRUM-298: มี comment → pending แล้วให้ AI ตรวจแบบ async หลัง commit (POST ไม่รอ AI)
     * ไม่มี comment (ให้แค่คะแนน) → approved ทันที ไม่เรียก AI
     */
    @Transactional
    public ReviewDto createReview(String email, String courseCode, CreateReviewRequestDto request) {
        String comment = validateAndNormalize(request);
        Course course = findCourse(courseCode);
        User user = findUser(email);

        String reason = ineligibleReason(user, course);
        if (ReviewException.ALREADY_REVIEWED.equals(reason)) {
            throw new ReviewException(HttpStatus.CONFLICT, reason, "คุณรีวิววิชานี้ไปแล้ว");
        }
        if (ReviewException.NOT_ENROLLED.equals(reason)) {
            throw new ReviewException(HttpStatus.FORBIDDEN, reason, "รีวิวได้เฉพาะวิชาที่เคยเรียนจบเทอมแล้ว");
        }

        Review review = new Review();
        review.setUserId(user.getId());
        review.setUser(user);
        review.setCourse(course);
        review.setOverallRating(request.overallRating());
        review.setDifficultyRating(request.difficultyRating());
        review.setWorkloadRating(request.workloadRating());
        review.setComment(comment);
        review.setUseDisplayName(Boolean.TRUE.equals(request.useDisplayName()));
        // DB default ยังเป็น approved — ต้อง set เองทุกครั้ง
        review.setStatus(comment == null ? ReviewStatus.approved : ReviewStatus.pending);
        review.setScanAttempts(0);

        Review saved;
        try {
            saved = reviewRepository.saveAndFlush(review);
        } catch (DataIntegrityViolationException e) {
            throw new ReviewException(HttpStatus.CONFLICT, ReviewException.ALREADY_REVIEWED, "คุณรีวิววิชานี้ไปแล้ว");
        }

        // listener ทำงานหลัง commit เท่านั้น (rollback = ไม่ตรวจ / ไม่ให้แต้ม)
        if (saved.getStatus() == ReviewStatus.pending) {
            eventPublisher.publishEvent(new ReviewSubmittedEvent(saved.getReviewId()));
        } else {
            eventPublisher.publishEvent(new ReviewApprovedEvent(saved.getReviewId()));
        }
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public MyReviewStatusDto getMyReviewStatus(String email, String courseCode) {
        Course course = findCourse(courseCode);
        User user = findUser(email);
        String reason = ineligibleReason(user, course);
        ReviewDto myReview = reviewRepository.findByUserIdAndCourse_CourseId(user.getId(), course.getCourseId())
                .map(ReviewsService::toDto)
                .orElse(null);
        return new MyReviewStatusDto(reason == null, reason, myReview);
    }

    @Transactional(readOnly = true)
    public List<ReviewableCourseDto> getReviewableCourses(String email) {
        User user = findUser(email);
        RegistrarStudent student = findRegistrarStudent(user);
        if (student == null) {
            return List.of();
        }

        Set<Integer> reviewedCourseIds = reviewRepository.findByUserIdOrderByCreatedAtDescReviewIdDesc(user.getId())
                .stream()
                .map(review -> review.getCourse().getCourseId())
                .collect(Collectors.toSet());

        Map<Integer, RegistrarEnrollment> latestByCourse = new LinkedHashMap<>();
        registrarEnrollmentRepository
                .findRegisteredEnrollmentsBeforeTerm(student.getStudentId(), currentAcademicYear(student),
                        student.getCurrentSemester())
                .stream()
                .filter(enrollment -> !reviewedCourseIds.contains(enrollment.getCourseId()))
                .sorted(Comparator.comparing(RegistrarEnrollment::getAcademicYear)
                        .thenComparing(RegistrarEnrollment::getSemester))
                .forEach(enrollment -> latestByCourse.put(enrollment.getCourseId(), enrollment));
        if (latestByCourse.isEmpty()) {
            return List.of();
        }

        List<Long> courseIds = latestByCourse.keySet().stream().map(Integer::longValue).toList();
        Map<Integer, Course> courses = courseRepository.findAllById(courseIds).stream()
                .collect(Collectors.toMap(Course::getCourseId, Function.identity()));

        return latestByCourse.values().stream()
                .filter(enrollment -> courses.containsKey(enrollment.getCourseId()))
                .sorted(Comparator.comparing(RegistrarEnrollment::getAcademicYear)
                        .thenComparing(RegistrarEnrollment::getSemester)
                        .reversed()
                        .thenComparing(enrollment -> courses.get(enrollment.getCourseId()).getCourseCode()))
                .map(enrollment -> {
                    Course course = courses.get(enrollment.getCourseId());
                    return new ReviewableCourseDto(
                            course.getCourseId(),
                            course.getCourseCode(),
                            course.getNameTh(),
                            course.getNameEn(),
                            course.getCredits(),
                            enrollment.getAcademicYear(),
                            enrollment.getAcademicYear() - student.getAdmissionYear() + 1,
                            enrollment.getSemester());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MyReviewDto> getMyReviews(String email) {
        User user = findUser(email);
        return reviewRepository.findByUserIdOrderByCreatedAtDescReviewIdDesc(user.getId()).stream()
                .map(review -> new MyReviewDto(
                        review.getReviewId(),
                        review.getCourse().getCourseCode(),
                        review.getCourse().getNameTh(),
                        review.getCourse().getNameEn(),
                        review.getOverallRating(),
                        review.getDifficultyRating(),
                        review.getWorkloadRating(),
                        review.getComment(),
                        selectedDisplayName(review),
                        review.isUseDisplayName(),
                        review.getStatus().name(),
                        review.getCreatedAt()))
                .toList();
    }

    private String ineligibleReason(User user, Course course) {
        if (reviewRepository.existsByUserIdAndCourse_CourseId(user.getId(), course.getCourseId())) {
            return ReviewException.ALREADY_REVIEWED;
        }
        RegistrarStudent student = findRegistrarStudent(user);
        if (student == null) {
            return ReviewException.NOT_ENROLLED;
        }
        boolean enrolled = registrarEnrollmentRepository.existsCompletedEnrollment(
                user.getStudentId(), course.getCourseId(), currentAcademicYear(student), student.getCurrentSemester());
        return enrolled ? null : ReviewException.NOT_ENROLLED;
    }

    private RegistrarStudent findRegistrarStudent(User user) {
        if (user.getStudentId() == null) {
            return null;
        }
        return registrarStudentRepository.findByStudentId(user.getStudentId()).orElse(null);
    }

    private static int currentAcademicYear(RegistrarStudent student) {
        return student.getAdmissionYear() + student.getCurrentYear() - 1;
    }

    private static String validateAndNormalize(CreateReviewRequestDto request) {
        if (request == null) {
            throw invalid("ไม่พบข้อมูลรีวิว");
        }
        requireRating(request.overallRating(), "overallRating");
        requireRating(request.difficultyRating(), "difficultyRating");
        requireRating(request.workloadRating(), "workloadRating");

        String comment = request.comment() == null ? null : request.comment().trim();
        if (comment != null && comment.isEmpty()) {
            comment = null;
        }
        if (comment != null && comment.length() > MAX_COMMENT_LENGTH) {
            throw invalid("comment ยาวได้ไม่เกิน " + MAX_COMMENT_LENGTH + " ตัวอักษร");
        }
        return comment;
    }

    private static void requireRating(Integer value, String field) {
        if (value == null || value < 1 || value > 5) {
            throw invalid(field + " ต้องเป็นจำนวนเต็ม 1-5");
        }
    }

    private static ReviewException invalid(String message) {
        return new ReviewException(HttpStatus.BAD_REQUEST, ReviewException.INVALID_REVIEW, message);
    }

    private Course findCourse(String courseCode) {
        return courseRepository.findByCourseCode(courseCode)
                .orElseThrow(() -> new CourseNotFoundException("Course with code '" + courseCode + "' not found"));
    }

    private User findUser(String email) {
        return userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    public static ReviewDto toDto(Review review) {
        return new ReviewDto(
                review.getReviewId(),
                selectedDisplayName(review),
                review.getOverallRating(),
                review.getDifficultyRating(),
                review.getWorkloadRating(),
                review.getComment(),
                review.isUseDisplayName(),
                review.getCreatedAt(),
                review.getStatus() == null ? null : review.getStatus().name().toUpperCase(Locale.ROOT)
        );
    }

    private static String selectedDisplayName(Review review) {
        User user = review.getUser();
        if (user == null) {
            return null;
        }
        if (review.isUseDisplayName()) {
            return user.getDisplayName();
        }
        String firstName = user.getFirstName() == null ? "" : user.getFirstName().trim();
        String lastName = user.getLastName() == null ? "" : user.getLastName().trim();
        String realName = (firstName + " " + lastName).trim();
        return realName.isEmpty() ? null : realName;
    }

    private ReviewSummaryDto buildSummary(Integer courseId) {
        ReviewRepository.ReviewStatsView stats =
                reviewRepository.getStats(courseId, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS);
        long reviewCount = stats.getReviewCount() != null ? stats.getReviewCount() : 0;

        List<Long> ratingCounts = new ArrayList<>(Collections.nCopies(5, 0L));
        for (ReviewRepository.RatingCountView row :
                reviewRepository.countByRating(courseId, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS)) {
            Integer rating = row.getRating();
            if (rating != null && rating >= 1 && rating <= 5) {
                ratingCounts.set(rating - 1, row.getTotal());
            }
        }

        return new ReviewSummaryDto(
                reviewCount,
                round1(stats.getAverageRating()),
                ratingCounts,
                round1(stats.getAverageDifficulty()),
                round1(stats.getAverageWorkload())
        );
    }

    private static Sort toSort(String sort) {
        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("reviewId"));
        return switch (sort == null ? "latest" : sort.toLowerCase()) {
            case "latest" -> newestFirst;
            case "highest" -> Sort.by(Sort.Order.desc("overallRating")).and(newestFirst);
            case "lowest" -> Sort.by(Sort.Order.asc("overallRating")).and(newestFirst);
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "sort ต้องเป็น latest, highest หรือ lowest");
        };
    }

    private static double round1(Double value) {
        return value == null ? 0.0 : Math.round(value * 10) / 10.0;
    }
}
