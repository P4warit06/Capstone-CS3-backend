package com.example.demo.services.reviews;

import com.example.demo.dtos.CourseReviewsResponseDto;
import com.example.demo.dtos.CreateReviewRequestDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.exceptions.ReviewException;
import com.example.demo.repository.CourseRepository;
import com.example.demo.repository.RegistrarEnrollmentRepository;
import com.example.demo.repository.RegistrarStudentRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SCRUM-291: ฝั่ง Student เห็น / นับเฉพาะรีวิว approved */
@ExtendWith(MockitoExtension.class)
class ReviewsServiceVisibilityTest {

    private static final String EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private ReviewRepository reviewRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private CourseRepository courseRepository;
    @Mock private UserRepository userRepository;
    @Mock private RegistrarStudentRepository registrarStudentRepository;
    @Mock private RegistrarEnrollmentRepository registrarEnrollmentRepository;

    @InjectMocks private ReviewsService reviewsService;

    private Course course;

    @BeforeEach
    void setUp() {
        course = new Course();
        course.setCourseId(5);
        course.setCourseCode("INT101");
    }

    @Test
    void onlyStudentVisibleStatusIsApproved() {
        assertEquals(ReviewStatus.approved, ReviewStatus.VISIBLE_TO_STUDENTS);
    }

    @Test
    void courseReviewsListAndSummaryUseApprovedOnly() {
        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        when(reviewRepository.findByCourse_CourseIdAndStatus(eq(5), eq(ReviewStatus.approved), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        ReviewRepository.ReviewStatsView stats = mock(ReviewRepository.ReviewStatsView.class);
        when(stats.getReviewCount()).thenReturn(0L);
        when(reviewRepository.getStats(5, ReviewStatus.approved)).thenReturn(stats);
        when(reviewRepository.countByRating(5, ReviewStatus.approved)).thenReturn(List.of());

        CourseReviewsResponseDto result = reviewsService.getCourseReviews("INT101", 0, 5, "latest");

        // ไม่เหลือรีวิว approved: count = 0, คะแนนคงเป็น 0.0 (response เดิม FE แสดง "—" เมื่อ reviewCount = 0)
        assertEquals(0, result.summary().reviewCount());
        assertEquals(0.0, result.summary().averageRating());
        assertEquals(List.of(0L, 0L, 0L, 0L, 0L), result.summary().ratingCounts());
        assertEquals(0, result.reviews().getTotalElements());
        verify(reviewRepository).findByCourse_CourseIdAndStatus(eq(5), eq(ReviewStatus.approved), any(Pageable.class));
    }

    @Test
    void authorWithHiddenOrDeletedReviewCannotReviewAgain() {
        User user = new User();
        user.setId(7);
        user.setStudentId("67130500005");
        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        // existsBy... ไม่กรองสถานะ → รีวิวที่ถูกซ่อน / ลบยังนับเป็นรีวิวของวิชานี้
        when(reviewRepository.existsByUserIdAndCourse_CourseId(7, 5)).thenReturn(true);

        ReviewException ex = assertThrows(ReviewException.class, () -> reviewsService.createReview(
                EMAIL, "INT101", new CreateReviewRequestDto(4, 3, 3, "ใหม่", false)));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(ReviewException.ALREADY_REVIEWED, ex.getCode());
        verify(reviewRepository, never()).saveAndFlush(any());
    }
}
