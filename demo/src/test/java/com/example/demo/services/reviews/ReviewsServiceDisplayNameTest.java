package com.example.demo.services.reviews;

import com.example.demo.dtos.CourseReviewsResponseDto;
import com.example.demo.dtos.CreateReviewRequestDto;
import com.example.demo.dtos.MyReviewStatusDto;
import com.example.demo.dtos.MyReviewDto;
import com.example.demo.dtos.ReviewDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.RegistrarStudent;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.repository.CourseRepository;
import com.example.demo.repository.RegistrarEnrollmentRepository;
import com.example.demo.repository.RegistrarStudentRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewsServiceDisplayNameTest {

    private static final String EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private ReviewRepository reviewRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private CourseRepository courseRepository;
    @Mock private UserRepository userRepository;
    @Mock private RegistrarStudentRepository registrarStudentRepository;
    @Mock private RegistrarEnrollmentRepository registrarEnrollmentRepository;

    @InjectMocks private ReviewsService reviewsService;

    private User user;
    private Course course;
    private RegistrarStudent student;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setId(7);
        user.setStudentId("67130500001");
        user.setFirstName("Real");
        user.setLastName("Name");
        user.setDisplayName("Alias One");

        course = new Course();
        course.setCourseId(11);
        course.setCourseCode("INT101");
        course.setNameTh("ชื่อวิชา");
        course.setNameEn("Course");
        course.setCredits(3);

        student = new RegistrarStudent();
        student.setStudentId("67130500001");
        student.setAdmissionYear(2567);
        student.setCurrentYear(2);
        student.setCurrentSemester(1);
    }

    @Test
    void postDefaultsMissingFlagToFalseAndReturnsRealName() {
        ReviewDto response = createReview(null);

        assertEquals("Real Name", response.displayName());
        assertFalse(response.useDisplayName());
        verifySavedFlag(false);
    }

    @Test
    void postFalseReturnsRealNameAndPersistsFalse() {
        ReviewDto response = createReview(false);

        assertEquals("Real Name", response.displayName());
        assertFalse(response.useDisplayName());
        verifySavedFlag(false);
    }

    @Test
    void postTrueReturnsCurrentAliasAndPersistsTrue() {
        ReviewDto response = createReview(true);

        assertEquals("Alias One", response.displayName());
        assertTrue(response.useDisplayName());
        verifySavedFlag(true);
    }

    @Test
    void courseReviewsReturnSelectedNameAndFlagAndUseLatestAlias() {
        Review realNameReview = review(1, false);
        Review aliasReview = review(2, true);
        ReviewRepository.ReviewStatsView reviewStats = stats();
        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        when(reviewRepository.findByCourse_CourseIdAndStatusIn(
                eq(11), eq(List.of(ReviewStatus.approved, ReviewStatus.flagged)), any()))
                .thenReturn(new PageImpl<>(List.of(realNameReview, aliasReview), PageRequest.of(0, 5), 2));
        when(reviewRepository.getStats(11, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS)).thenReturn(reviewStats);
        when(reviewRepository.countByRating(11, ReviewStatus.STATUSES_COUNTED_IN_COURSE_STATS)).thenReturn(List.of());

        CourseReviewsResponseDto firstResponse = reviewsService.getCourseReviews("INT101", 0, 5, "latest");

        assertEquals("Real Name", firstResponse.reviews().getContent().get(0).displayName());
        assertFalse(firstResponse.reviews().getContent().get(0).useDisplayName());
        assertEquals("Alias One", firstResponse.reviews().getContent().get(1).displayName());
        assertTrue(firstResponse.reviews().getContent().get(1).useDisplayName());

        user.setDisplayName("Alias Two");
        CourseReviewsResponseDto afterRename = reviewsService.getCourseReviews("INT101", 0, 5, "latest");
        assertEquals("Alias Two", afterRename.reviews().getContent().get(1).displayName());
    }

    @Test
    void reviewStatusReturnsSelectedNameAndFlag() {
        Review review = review(3, true);
        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        when(reviewRepository.existsByUserIdAndCourse_CourseId(7, 11)).thenReturn(true);
        when(reviewRepository.findByUserIdAndCourse_CourseId(7, 11)).thenReturn(Optional.of(review));

        MyReviewStatusDto response = reviewsService.getMyReviewStatus(EMAIL, "INT101");

        assertNotNull(response.myReview());
        assertEquals("Alias One", response.myReview().displayName());
        assertTrue(response.myReview().useDisplayName());
        user.setDisplayName("Alias Two");
        assertEquals("Alias Two", ReviewsService.toDto(review).displayName());
    }

    @Test
    void myReviewsReturnSelectedNameAndFlagAndTrackAliasChanges() {
        Review realNameReview = review(4, false);
        Review aliasReview = review(5, true);
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        when(reviewRepository.findByUserIdOrderByCreatedAtDescReviewIdDesc(7))
                .thenReturn(List.of(realNameReview, aliasReview));

        List<MyReviewDto> firstResponse = reviewsService.getMyReviews(EMAIL);
        assertEquals("Real Name", firstResponse.get(0).displayName());
        assertFalse(firstResponse.get(0).useDisplayName());
        assertEquals("Alias One", firstResponse.get(1).displayName());
        assertTrue(firstResponse.get(1).useDisplayName());

        user.setDisplayName("Alias Two");
        List<MyReviewDto> afterRename = reviewsService.getMyReviews(EMAIL);
        assertEquals("Alias Two", afterRename.get(1).displayName());
        assertEquals("Real Name", afterRename.get(0).displayName());
    }

    private ReviewDto createReview(Boolean useDisplayName) {
        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        when(reviewRepository.existsByUserIdAndCourse_CourseId(7, 11)).thenReturn(false);
        when(registrarStudentRepository.findByStudentId("67130500001")).thenReturn(Optional.of(student));
        when(registrarEnrollmentRepository.existsCompletedEnrollment(
                "67130500001", 11, 2568, 1)).thenReturn(true);
        when(reviewRepository.saveAndFlush(any(Review.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        return reviewsService.createReview(EMAIL, "INT101",
                new CreateReviewRequestDto(4, 3, 2, "Review", useDisplayName));
    }

    private void verifySavedFlag(boolean expected) {
        ArgumentCaptor<Review> captor = ArgumentCaptor.forClass(Review.class);
        verify(reviewRepository).saveAndFlush(captor.capture());
        assertEquals(expected, captor.getValue().isUseDisplayName());
    }

    private Review review(int id, boolean useDisplayName) {
        Review review = new Review();
        review.setReviewId(id);
        review.setUserId(user.getId());
        review.setUser(user);
        review.setCourse(course);
        review.setOverallRating(4);
        review.setDifficultyRating(3);
        review.setWorkloadRating(2);
        review.setUseDisplayName(useDisplayName);
        review.setStatus(ReviewStatus.approved);
        return review;
    }

    private static ReviewRepository.ReviewStatsView stats() {
        ReviewRepository.ReviewStatsView stats = org.mockito.Mockito.mock(ReviewRepository.ReviewStatsView.class);
        when(stats.getReviewCount()).thenReturn(2L);
        when(stats.getAverageRating()).thenReturn(4.0);
        when(stats.getAverageDifficulty()).thenReturn(3.0);
        when(stats.getAverageWorkload()).thenReturn(2.0);
        return stats;
    }
}
