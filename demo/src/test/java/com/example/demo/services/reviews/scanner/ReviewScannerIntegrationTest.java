package com.example.demo.services.reviews.scanner;

import com.example.demo.dtos.CreateReviewRequestDto;
import com.example.demo.dtos.ReviewDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.CurriculumVersion;
import com.example.demo.entity.RegistrarEnrollment;
import com.example.demo.entity.RegistrarStudent;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewScan;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.ScanCategory;
import com.example.demo.entity.ScanVerdict;
import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.repository.CourseRepository;
import com.example.demo.repository.RegistrarEnrollmentRepository;
import com.example.demo.repository.RegistrarStudentRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.ReviewScanRepository;
import com.example.demo.repository.UserRepository;
import com.example.demo.services.reviews.ReviewsService;
import com.example.demo.services.reviews.events.ReviewApprovedEvent;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SCRUM-298 / SCRUM-299: flow จริงบน H2 (มี CHECK ของ review_scans เหมือน DB จริง) — AI เป็น mock
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:review-scanner-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:course-sort-schema.sql",
        "spring.jpa.properties.hibernate.hbm2ddl.import_files=/review-scans-checks.sql",
        "review-scanner.retry.enabled=false"
})
@RecordApplicationEvents
class ReviewScannerIntegrationTest {

    private static final String EMAIL = "scanner.student@ad.sit.kmutt.ac.th";
    private static final String STUDENT_ID = "67130509999";

    @MockitoBean private TyphoonClient typhoonClient;

    @Autowired private ReviewsService reviewsService;
    @Autowired private ReviewScannerService scannerService;
    @Autowired private ReviewRepository reviewRepository;
    @Autowired private ReviewScanRepository reviewScanRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RegistrarStudentRepository registrarStudentRepository;
    @Autowired private RegistrarEnrollmentRepository registrarEnrollmentRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ApplicationEvents events;

    private int sequence;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM review_scans");
        jdbcTemplate.update("DELETE FROM reviews");
        jdbcTemplate.update("DELETE FROM registrar_enrollments");
        jdbcTemplate.update("DELETE FROM registrar_students");
        jdbcTemplate.update("DELETE FROM users");
        jdbcTemplate.update("DELETE FROM courses");
        jdbcTemplate.update("DELETE FROM curriculum_versions");
    }

    // ---------- SCRUM-298: POST ----------

    @Test
    void postWithCommentReturnsPendingWithoutWaitingForAiThenScansAfterCommit() throws Exception {
        Course course = seedEnrolledStudentAndCourse();
        CountDownLatch aiCalled = new CountDownLatch(1);
        CountDownLatch releaseAi = new CountDownLatch(1);
        AtomicReference<String> aiThread = new AtomicReference<>();
        when(typhoonClient.scan(anyInt(), anyString(), anyString())).thenAnswer(invocation -> {
            aiThread.set(Thread.currentThread().getName());
            aiCalled.countDown();
            releaseAi.await(10, TimeUnit.SECONDS);
            return new ScanResult(ScanVerdict.pass, null, "ok", "m", 5);
        });

        long start = System.nanoTime();
        ReviewDto created = reviewsService.createReview(EMAIL, course.getCourseCode(),
                new CreateReviewRequestDto(4, 3, 3, "อาจารย์สอนเข้าใจง่าย", false));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // POST คืนทันที ขณะที่ AI ยังค้างอยู่
        assertEquals("pending", created.status());
        assertTrue(elapsedMs < 5_000, "POST waited for AI: " + elapsedMs + "ms");
        assertTrue(aiCalled.await(5, TimeUnit.SECONDS), "AI was not called after commit");
        assertTrue(aiThread.get().startsWith("review-scanner-"), aiThread.get());
        assertEquals(ReviewStatus.pending, status(created.reviewId()));

        releaseAi.countDown();
        awaitStatus(created.reviewId(), ReviewStatus.approved);
        assertEquals(1, reload(created.reviewId()).getScanAttempts());
    }

    @Test
    void postWithoutCommentIsApprovedImmediatelyAndNeverCallsAi() {
        Course course = seedEnrolledStudentAndCourse();

        ReviewDto created = reviewsService.createReview(EMAIL, course.getCourseCode(),
                new CreateReviewRequestDto(5, 2, 2, "   ", true));

        assertEquals("approved", created.status());
        assertEquals(ReviewStatus.approved, status(created.reviewId()));
        verify(typhoonClient, after(300).never()).scan(any(), any(), any());
        assertEquals(1, events.stream(ReviewApprovedEvent.class).count());
    }

    // ---------- SCRUM-299: scanner ----------

    @Test
    void passApprovesAndRecordsScan() {
        Integer id = seedReview(ReviewStatus.pending, 0);
        when(typhoonClient.scan(any(), any(), any())).thenReturn(new ScanResult(ScanVerdict.pass, null, "ปกติ", "m", 12));

        assertEquals(ReviewScannerService.Outcome.APPROVED, scannerService.scan(id));

        Review review = reload(id);
        assertEquals(ReviewStatus.approved, review.getStatus());
        assertEquals(1, review.getScanAttempts());
        List<ReviewScan> scans = reviewScanRepository.findByReviewIdOrderByReviewScanIdAsc(id);
        assertEquals(1, scans.size());
        assertEquals(ScanVerdict.pass, scans.get(0).getVerdict());
        assertNull(scans.get(0).getCategory());
        assertEquals(12, scans.get(0).getLatencyMs());
        assertEquals(1, events.stream(ReviewApprovedEvent.class).filter(e -> e.reviewId().equals(id)).count());
    }

    @Test
    void flagMarksFlaggedWithReason() {
        Integer id = seedReview(ReviewStatus.pending, 0);
        when(typhoonClient.scan(any(), any(), any()))
                .thenReturn(new ScanResult(ScanVerdict.flag, ScanCategory.profanity, "มีคำหยาบ", "m", 20));

        assertEquals(ReviewScannerService.Outcome.FLAGGED, scannerService.scan(id));

        Review review = reload(id);
        assertEquals(ReviewStatus.flagged, review.getStatus());
        assertEquals(1, review.getScanAttempts());
        assertEquals("AI Scanner: profanity — มีคำหยาบ", review.getModerationReason());
        ReviewScan scan = reviewScanRepository.findByReviewIdOrderByReviewScanIdAsc(id).get(0);
        assertEquals(ScanVerdict.flag, scan.getVerdict());
        assertEquals(ScanCategory.profanity, scan.getCategory());
        assertEquals(0, events.stream(ReviewApprovedEvent.class).count());
    }

    @Test
    void errorKeepsPendingAndRetryJobPicksItUpLater() {
        Integer id = seedReview(ReviewStatus.pending, 0);
        when(typhoonClient.scan(any(), any(), any()))
                .thenReturn(ScanResult.error("TIMEOUT", "m", 15000))
                .thenReturn(new ScanResult(ScanVerdict.pass, null, null, "m", 10));

        assertEquals(ReviewScannerService.Outcome.RETRY_LATER, scannerService.scan(id));
        Review review = reload(id);
        assertEquals(ReviewStatus.pending, review.getStatus());
        assertEquals(1, review.getScanAttempts());
        ReviewScan scan = reviewScanRepository.findByReviewIdOrderByReviewScanIdAsc(id).get(0);
        assertEquals(ScanVerdict.error, scan.getVerdict());
        assertNull(scan.getCategory());
        assertEquals("TIMEOUT", scan.getReason());

        // ยังไม่ครบ 2 นาที → retry job ยังไม่หยิบ
        ReviewScanRetryJob job = new ReviewScanRetryJob(reviewRepository, scannerService);
        job.retryPendingScans();
        verify(typhoonClient, times(1)).scan(any(), any(), any());

        ageReview(id, 3);
        job.retryPendingScans();

        review = reload(id);
        assertEquals(ReviewStatus.approved, review.getStatus());
        assertEquals(2, review.getScanAttempts());
    }

    @Test
    void threeFailuresFlagWithScannerErrorAndNeverAutoApprove() {
        Integer id = seedReview(ReviewStatus.pending, 0);
        when(typhoonClient.scan(any(), any(), any())).thenReturn(ScanResult.error("HTTP_500", "m", 30));

        assertEquals(ReviewScannerService.Outcome.RETRY_LATER, scannerService.scan(id));
        assertEquals(ReviewScannerService.Outcome.RETRY_LATER, scannerService.scan(id));
        assertEquals(ReviewScannerService.Outcome.FLAGGED_SCANNER_ERROR, scannerService.scan(id));
        // ครบแล้ว — ไม่เรียก AI อีก
        assertEquals(ReviewScannerService.Outcome.SKIPPED, scannerService.scan(id));
        verify(typhoonClient, times(3)).scan(any(), any(), any());

        Review review = reload(id);
        assertEquals(ReviewStatus.flagged, review.getStatus());
        assertEquals(3, review.getScanAttempts());
        assertEquals(ReviewScannerService.EXHAUSTED_REASON, review.getModerationReason());
        List<ReviewScan> scans = reviewScanRepository.findByReviewIdOrderByReviewScanIdAsc(id);
        assertEquals(3, scans.size());
        assertNull(scans.get(0).getCategory());
        assertNull(scans.get(1).getCategory());
        assertEquals(ScanVerdict.error, scans.get(2).getVerdict());
        assertEquals(ScanCategory.scanner_error, scans.get(2).getCategory());
        assertEquals(0, events.stream(ReviewApprovedEvent.class).count());
    }

    @Test
    void rerunDoesNotTouchNonPendingReview() {
        Integer id = seedReview(ReviewStatus.hidden, 1);

        assertEquals(ReviewScannerService.Outcome.SKIPPED, scannerService.scan(id));

        verify(typhoonClient, never()).scan(any(), any(), any());
        Review review = reload(id);
        assertEquals(ReviewStatus.hidden, review.getStatus());
        assertEquals(1, review.getScanAttempts());
    }

    @Test
    void staffChangeDuringAiCallWins() {
        Integer id = seedReview(ReviewStatus.pending, 0);
        // ระหว่างรอ AI Staff ซ่อนรีวิวไปแล้ว → ผล AI ต้องไม่ทับ
        when(typhoonClient.scan(any(), any(), any())).thenAnswer(invocation -> {
            jdbcTemplate.update("UPDATE reviews SET status = 'hidden' WHERE review_id = ?", id);
            return new ScanResult(ScanVerdict.pass, null, null, "m", 10);
        });

        assertEquals(ReviewScannerService.Outcome.SKIPPED, scannerService.scan(id));

        Review review = reload(id);
        assertEquals(ReviewStatus.hidden, review.getStatus());
        assertEquals(0, review.getScanAttempts());
        assertEquals(1, reviewScanRepository.findByReviewIdOrderByReviewScanIdAsc(id).size());
        assertEquals(0, events.stream(ReviewApprovedEvent.class).count());
    }

    @Test
    void retryCandidatesAreOldPendingUnderMaxAttemptsOldestFirst() {
        Integer newer = seedReview(ReviewStatus.pending, 1);
        Integer older = seedReview(ReviewStatus.pending, 0);
        Integer exhausted = seedReview(ReviewStatus.pending, 3);
        Integer recent = seedReview(ReviewStatus.pending, 0);
        Integer approved = seedReview(ReviewStatus.approved, 0);
        ageReview(newer, 5);
        ageReview(older, 10);
        ageReview(exhausted, 10);
        ageReview(approved, 10);

        List<Integer> ids = reviewRepository.findScanRetryCandidates(ReviewStatus.pending,
                LocalDateTime.now().minusMinutes(2), ReviewScannerService.MAX_SCAN_ATTEMPTS, PageRequest.of(0, 20));

        assertEquals(List.of(older, newer), ids);
        assertTrue(!ids.contains(recent));
    }

    // ---------- helpers ----------

    private Course seedEnrolledStudentAndCourse() {
        Course course = saveCourse();
        CurriculumVersion curriculum = transactionTemplate.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            CurriculumVersion version = new CurriculumVersion();
            version.setVersionName("Test curriculum");
            version.setAcademicYear(2025);
            version.setTotalCredits(120);
            version.setIsActive(true);
            version.setCreatedAt(now);
            version.setUpdatedAt(now);
            entityManager.persist(version);
            return version;
        });

        RegistrarStudent student = new RegistrarStudent();
        student.setStudentId(STUDENT_ID);
        student.setFirstNameTh("ทดสอบ");
        student.setLastNameTh("ระบบ");
        student.setAdmissionYear(2567);
        student.setCurrentYear(2);
        student.setCurrentSemester(2);
        student.setCurriculumVersion(curriculum);
        registrarStudentRepository.save(student);

        RegistrarEnrollment enrollment = new RegistrarEnrollment();
        enrollment.setStudentId(STUDENT_ID);
        enrollment.setCourseId(course.getCourseId());
        enrollment.setAcademicYear(2568);
        enrollment.setSemester(1);
        enrollment.setStatus("registered");
        registrarEnrollmentRepository.save(enrollment);

        User user = newUser();
        user.setEmail(EMAIL);
        user.setStudentId(STUDENT_ID);
        userRepository.save(user);
        return course;
    }

    private Integer seedReview(ReviewStatus status, int attempts) {
        Course course = saveCourse();
        User user = userRepository.save(newUser());
        Review review = new Review();
        review.setUserId(user.getId());
        review.setCourse(course);
        review.setOverallRating(4);
        review.setDifficultyRating(3);
        review.setWorkloadRating(3);
        review.setComment("เนื้อหาดี งานเยอะ");
        review.setStatus(status);
        review.setScanAttempts(attempts);
        return reviewRepository.save(review).getReviewId();
    }

    private Course saveCourse() {
        LocalDateTime now = LocalDateTime.now();
        Course course = new Course();
        course.setCourseCode("SCN" + (++sequence));
        course.setNameTh("วิชาทดสอบ");
        course.setNameEn("Test course");
        course.setCredits(3);
        course.setIsActive(true);
        course.setCreatedAt(now);
        course.setUpdatedAt(now);
        return courseRepository.save(course);
    }

    private User newUser() {
        User user = new User();
        user.setEmail("u" + (++sequence) + "@example.com");
        user.setFirstName("Test");
        user.setLastName("User");
        user.setDisplayName("Tester" + sequence);
        user.setRole(UserRole.student);
        return user;
    }

    private void ageReview(Integer id, int minutes) {
        jdbcTemplate.update("UPDATE reviews SET updated_at = ? WHERE review_id = ?",
                LocalDateTime.now().minusMinutes(minutes), id);
    }

    private Review reload(Integer id) {
        return reviewRepository.findById(id).orElseThrow();
    }

    private ReviewStatus status(Integer id) {
        return reload(id).getStatus();
    }

    private void awaitStatus(Integer id, ReviewStatus expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            if (status(id) == expected) {
                return;
            }
            Thread.sleep(50);
        }
        assertEquals(expected, status(id));
    }
}
