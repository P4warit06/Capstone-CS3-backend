package com.example.demo.services.reviews;

import com.example.demo.dtos.CreateReviewRequestDto;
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
import com.example.demo.services.reviews.events.ReviewApprovedEvent;
import com.example.demo.services.reviews.events.ReviewSubmittedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** SCRUM-298: มี comment → pending + ส่ง AI ตรวจ, ไม่มี comment → approved ทันที */
@ExtendWith(MockitoExtension.class)
class ReviewsServiceCreateStatusTest {

    private static final String EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private ReviewRepository reviewRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private CourseRepository courseRepository;
    @Mock private UserRepository userRepository;
    @Mock private RegistrarStudentRepository registrarStudentRepository;
    @Mock private RegistrarEnrollmentRepository registrarEnrollmentRepository;

    @InjectMocks private ReviewsService reviewsService;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(7);
        user.setStudentId("67130500001");
        user.setDisplayName("Alias");

        Course course = new Course();
        course.setCourseId(11);
        course.setCourseCode("INT101");

        RegistrarStudent student = new RegistrarStudent();
        student.setStudentId("67130500001");
        student.setAdmissionYear(2567);
        student.setCurrentYear(2);
        student.setCurrentSemester(1);

        when(courseRepository.findByCourseCode("INT101")).thenReturn(Optional.of(course));
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        when(reviewRepository.existsByUserIdAndCourse_CourseId(7, 11)).thenReturn(false);
        when(registrarStudentRepository.findByStudentId("67130500001")).thenReturn(Optional.of(student));
        when(registrarEnrollmentRepository.existsCompletedEnrollment("67130500001", 11, 2568, 1)).thenReturn(true);
        when(reviewRepository.saveAndFlush(any(Review.class))).thenAnswer(invocation -> {
            Review review = invocation.getArgument(0);
            review.setReviewId(99);
            return review;
        });
    }

    @Test
    void withCommentIsSavedPendingAndSubmittedForScan() {
        ReviewDto response = create("  เนื้อหาดีมาก  ");

        assertEquals("PENDING", response.status());
        Review saved = savedReview();
        assertEquals(ReviewStatus.pending, saved.getStatus());
        assertEquals(0, saved.getScanAttempts());
        assertEquals("เนื้อหาดีมาก", saved.getComment());
        verify(eventPublisher).publishEvent(new ReviewSubmittedEvent(99));
        verifyNoMoreInteractions(eventPublisher);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void withoutCommentIsApprovedImmediatelyWithoutScan(String comment) {
        ReviewDto response = create(comment);

        assertEquals("APPROVED", response.status());
        assertEquals(ReviewStatus.approved, savedReview().getStatus());
        verify(eventPublisher).publishEvent(new ReviewApprovedEvent(99));
        verifyNoMoreInteractions(eventPublisher);
    }

    private ReviewDto create(String comment) {
        return reviewsService.createReview(EMAIL, "INT101", new CreateReviewRequestDto(4, 3, 2, comment, true));
    }

    private Review savedReview() {
        ArgumentCaptor<Review> captor = ArgumentCaptor.forClass(Review.class);
        verify(reviewRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }
}
