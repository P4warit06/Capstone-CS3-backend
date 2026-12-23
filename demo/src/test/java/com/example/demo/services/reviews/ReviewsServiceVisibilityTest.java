package com.example.demo.services.reviews;

import com.example.demo.dtos.CourseReviewsResponseDto;
import com.example.demo.dtos.CreateReviewRequestDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.Review;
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

/** Student-visible reviews and course metrics include approved and flagged reviews. */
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
    void approvedAndFlaggedReviewsCountInCourseStats() {
        assertEquals(List.of(ReviewStatus.approved, ReviewStatus.flagged),
                ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS);
    }

    @Test
    void courseReviewsListAndSummaryIncludeApprovedAndFlagged() {
        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        User author = new User();
        author.setFirstName("Test");
        author.setLastName("Author");
        Review approved = review(1, author, ReviewStatus.approved, 4);
        Review flagged = review(2, author, ReviewStatus.flagged, 5);
        when(reviewRepository.findByCourse_CourseIdAndStatusIn(
                eq(5), eq(List.of(ReviewStatus.approved, ReviewStatus.flagged)), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(approved, flagged), org.springframework.data.domain.PageRequest.of(0, 5), 2));
        ReviewRepository.ReviewStatsView stats = mock(ReviewRepository.ReviewStatsView.class);
        when(stats.getReviewCount()).thenReturn(2L);
        when(stats.getAverageRating()).thenReturn(4.5);
        when(reviewRepository.getStats(5, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS)).thenReturn(stats);
        ReviewRepository.RatingCountView ratingFour = mock(ReviewRepository.RatingCountView.class);
        when(ratingFour.getRating()).thenReturn(4);
        when(ratingFour.getTotal()).thenReturn(1L);
        ReviewRepository.RatingCountView ratingFive = mock(ReviewRepository.RatingCountView.class);
        when(ratingFive.getRating()).thenReturn(5);
        when(ratingFive.getTotal()).thenReturn(1L);
        when(reviewRepository.countByRating(5, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS))
                .thenReturn(List.of(ratingFour, ratingFive));

        CourseReviewsResponseDto result = reviewsService.getCourseReviews("INT101", 0, 5, "latest");

        assertEquals(2, result.summary().reviewCount());
        assertEquals(4.5, result.summary().averageRating());
        assertEquals(List.of(0L, 0L, 0L, 1L, 1L), result.summary().ratingCounts());
        assertEquals(2, result.reviews().getTotalElements());
        assertEquals("APPROVED", result.reviews().getContent().get(0).status());
        assertEquals("FLAGGED", result.reviews().getContent().get(1).status());
        verify(reviewRepository).findByCourse_CourseIdAndStatusIn(
                eq(5), eq(List.of(ReviewStatus.approved, ReviewStatus.flagged)), any(Pageable.class));
        verify(reviewRepository).getStats(5, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS);
    }

    private static Review review(int id, User author, ReviewStatus status, int rating) {
        Review review = new Review();
        review.setReviewId(id);
        review.setUser(author);
        review.setUseDisplayName(true);
        review.setStatus(status);
        review.setOverallRating(rating);
        review.setDifficultyRating(3);
        review.setWorkloadRating(2);
        return review;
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
