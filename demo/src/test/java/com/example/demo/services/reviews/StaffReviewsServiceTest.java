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
import com.example.demo.services.reviews.events.ReviewApprovedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StaffReviewsServiceTest {

    private static final String STAFF_EMAIL = "staff.mock@ad.sit.kmutt.ac.th";
    private static final String STUDENT_EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private ReviewRepository reviewRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private UserRepository userRepository;

    @InjectMocks private StaffReviewsService service;

    private User staff;

    @BeforeEach
    void setUp() {
        staff = user(3, "staff01", UserRole.staff);
    }

    // ---------- hide ----------

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"approved", "flagged"})
    void hideFromApprovedOrFlaggedRecordsModeration(ReviewStatus from) {
        Review review = review(45, from);
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review));

        StaffReviewDto result = service.hide(STAFF_EMAIL, 45, new ModerationReasonRequestDto("  มีคำไม่สุภาพ  "));

        assertEquals("HIDDEN", result.status());
        assertEquals("มีคำไม่สุภาพ", result.moderationReason());
        assertEquals(3, result.moderatedBy().id());
        assertEquals("staff01", result.moderatedBy().displayName());
        assertNotNull(result.moderatedAt());
        assertEquals(ReviewStatus.hidden, review.getStatus());
        verify(reviewRepository).saveAndFlush(review);
    }

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"hidden", "deleted", "pending"})
    void hideFromOtherStatesIsConflict(ReviewStatus from) {
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review(45, from)));

        StaffReviewException ex = assertThrows(StaffReviewException.class,
                () -> service.hide(STAFF_EMAIL, 45, new ModerationReasonRequestDto("เหตุผล")));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(StaffReviewException.INVALID_REVIEW_STATE, ex.getError());
        assertEquals("ไม่สามารถทำรายการนี้ได้ เนื่องจากรีวิวอยู่ในสถานะ " + from.name().toUpperCase(), ex.getMessage());
        verify(reviewRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void hideWithoutReasonIsBadRequest(String reason) {
        givenStaff();

        StaffReviewException ex = assertThrows(StaffReviewException.class,
                () -> service.hide(STAFF_EMAIL, 45, new ModerationReasonRequestDto(reason)));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals(StaffReviewException.REASON_REQUIRED, ex.getError());
    }

    @Test
    void hideWithMissingBodyOrTooLongReasonIsBadRequest() {
        givenStaff();

        assertEquals(StaffReviewException.REASON_REQUIRED, assertThrows(StaffReviewException.class,
                () -> service.hide(STAFF_EMAIL, 45, null)).getError());
        assertEquals(StaffReviewException.REASON_REQUIRED, assertThrows(StaffReviewException.class,
                () -> service.hide(STAFF_EMAIL, 45, new ModerationReasonRequestDto("ก".repeat(501)))).getError());
    }

    @Test
    void reasonOf500CharactersIsAccepted() {
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review(45, ReviewStatus.approved)));

        StaffReviewDto result = service.hide(STAFF_EMAIL, 45, new ModerationReasonRequestDto("ก".repeat(500)));

        assertEquals(500, result.moderationReason().length());
    }

    // ---------- unhide ----------

    @Test
    void unhideReturnsToApprovedAndKeepsModerationHistory() {
        User previousStaff = user(9, "staff02", UserRole.staff);
        Review review = review(45, ReviewStatus.hidden);
        review.setModeratedBy(previousStaff);
        review.setModerationReason("มีคำไม่สุภาพ");
        review.setModeratedAt(LocalDateTime.of(2026, 12, 15, 10, 30));
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review));

        StaffReviewDto result = service.unhide(STAFF_EMAIL, 45);

        assertEquals("APPROVED", result.status());
        assertEquals(3, result.moderatedBy().id());
        assertEquals("มีคำไม่สุภาพ", result.moderationReason());
        assertNotNull(result.moderatedAt());
        verify(eventPublisher).publishEvent(new ReviewApprovedEvent(45));
    }

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"approved", "flagged", "deleted", "pending"})
    void unhideFromNonHiddenIsConflict(ReviewStatus from) {
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review(45, from)));

        StaffReviewException ex = assertThrows(StaffReviewException.class, () -> service.unhide(STAFF_EMAIL, 45));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    // ---------- approve (SCRUM-295) ----------

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"flagged", "pending"})
    void approveFromFlaggedOrPendingKeepsAiReasonAndPublishesEvent(ReviewStatus from) {
        Review review = review(45, from);
        review.setModerationReason("AI Scanner: spam");
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review));

        StaffReviewDto result = service.approve(STAFF_EMAIL, 45);

        assertEquals("APPROVED", result.status());
        assertEquals(3, result.moderatedBy().id());
        assertEquals("AI Scanner: spam", result.moderationReason());
        assertEquals(ReviewStatus.approved, review.getStatus());
        verify(reviewRepository).saveAndFlush(review);
        verify(eventPublisher).publishEvent(new ReviewApprovedEvent(45));
    }

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"approved", "hidden", "deleted"})
    void approveFromOtherStatesIsConflict(ReviewStatus from) {
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review(45, from)));

        assertEquals(HttpStatus.CONFLICT,
                assertThrows(StaffReviewException.class, () -> service.approve(STAFF_EMAIL, 45)).getStatus());
        verify(eventPublisher, never()).publishEvent(any());
    }

    // ---------- delete ----------

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"approved", "flagged", "hidden"})
    void deleteIsSoftDelete(ReviewStatus from) {
        Review review = review(45, from);
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review));

        StaffReviewDto result = service.delete(STAFF_EMAIL, 45, new ModerationReasonRequestDto("สแปม"));

        assertEquals("DELETED", result.status());
        assertEquals("สแปม", result.moderationReason());
        verify(reviewRepository).saveAndFlush(review);
        verify(reviewRepository, never()).delete(any());
    }

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"deleted", "pending"})
    void deleteFromDeletedOrPendingIsConflict(ReviewStatus from) {
        givenStaff();
        when(reviewRepository.findByIdForUpdate(45)).thenReturn(Optional.of(review(45, from)));

        assertEquals(HttpStatus.CONFLICT, assertThrows(StaffReviewException.class,
                () -> service.delete(STAFF_EMAIL, 45, new ModerationReasonRequestDto("สแปม"))).getStatus());
    }

    // ---------- common ----------

    @Test
    void unknownReviewIsNotFound() {
        givenStaff();
        when(reviewRepository.findByIdForUpdate(999)).thenReturn(Optional.empty());

        StaffReviewException ex = assertThrows(StaffReviewException.class,
                () -> service.hide(STAFF_EMAIL, 999, new ModerationReasonRequestDto("เหตุผล")));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        assertEquals(StaffReviewException.REVIEW_NOT_FOUND, ex.getError());
    }

    @Test
    void nonStaffIsForbidden() {
        when(userRepository.findByEmailIgnoreCase(STUDENT_EMAIL))
                .thenReturn(Optional.of(user(7, "student", UserRole.student)));

        StaffReviewException ex = assertThrows(StaffReviewException.class,
                () -> service.unhide(STUDENT_EMAIL, 45));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals(StaffReviewException.FORBIDDEN, ex.getError());
        verify(reviewRepository, never()).findByIdForUpdate(any());
    }

    // ---------- list ----------

    @Test
    void listWithoutFiltersUsesDefaultsAndMapsNeverModeratedReviewToNulls() {
        givenStaff();
        when(reviewRepository.findAllForStaff(any(Pageable.class)))
                .thenAnswer(inv -> new PageImpl<>(List.of(review(1, ReviewStatus.approved)), inv.getArgument(0), 37));

        PagedResponseDto<StaffReviewDto> result = service.getReviews(STAFF_EMAIL, null, null, null, null);

        assertEquals(0, result.getPage());
        assertEquals(20, result.getSize());
        assertEquals(37, result.getTotalElements());
        assertEquals(2, result.getTotalPages());
        StaffReviewDto dto = result.getContent().get(0);
        assertEquals("APPROVED", dto.status());
        assertEquals("INT201", dto.courseCode());
        assertEquals("Client-Side Web Programming", dto.courseName());
        assertEquals("SIT_Coder", dto.authorDisplayName());
        assertNull(dto.moderatedBy());
        assertNull(dto.moderationReason());
        assertNull(dto.moderatedAt());
        assertEquals("+07:00", dto.createdAt().getOffset().getId());
    }

    @Test
    void listFiltersByStatusCaseInsensitiveAndCourseCode() {
        givenStaff();
        when(reviewRepository.findByStatusAndCourse_CourseCode(eq(ReviewStatus.hidden), eq("INT201"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.getReviews(STAFF_EMAIL, "Hidden", " INT201 ", 0, 10);

        verify(reviewRepository).findByStatusAndCourse_CourseCode(eq(ReviewStatus.hidden), eq("INT201"), any(Pageable.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"VISIBLE", "abc"})
    void listWithInvalidStatusIsBadRequest(String status) {
        givenStaff();

        StaffReviewException ex = assertThrows(StaffReviewException.class,
                () -> service.getReviews(STAFF_EMAIL, status, null, null, null));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals(StaffReviewException.INVALID_STATUS_FILTER, ex.getError());
    }

    @Test
    void listCanFilterPendingReviews() {
        givenStaff();
        when(reviewRepository.findByStatus(eq(ReviewStatus.pending), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.getReviews(STAFF_EMAIL, "PENDING", null, null, null);

        verify(reviewRepository).findByStatus(eq(ReviewStatus.pending), any(Pageable.class));
    }

    // ---------- helpers ----------

    private void givenStaff() {
        when(userRepository.findByEmailIgnoreCase(STAFF_EMAIL)).thenReturn(Optional.of(staff));
    }

    private static User user(int id, String displayName, UserRole role) {
        User user = new User();
        user.setId(id);
        user.setDisplayName(displayName);
        user.setRole(role);
        return user;
    }

    private static Review review(int id, ReviewStatus status) {
        Course course = new Course();
        course.setCourseCode("INT201");
        course.setNameEn("Client-Side Web Programming");

        Review review = new Review();
        review.setReviewId(id);
        review.setUser(user(12, "SIT_Coder", UserRole.student));
        review.setCourse(course);
        review.setOverallRating(2);
        review.setDifficultyRating(4);
        review.setWorkloadRating(5);
        review.setComment("...");
        review.setStatus(status);
        review.setCreatedAt(LocalDateTime.of(2026, 11, 20, 14, 0));
        return review;
    }
}
