package com.example.demo.services.reviews.scanner;

import com.example.demo.dtos.ReviewScannerStatusDto;
import com.example.demo.entity.Course;
import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewStatus;
import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.exceptions.StaffReviewException;
import com.example.demo.repository.CourseRepository;
import com.example.demo.repository.ReviewRepository;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SCRUM-295: GET /v1/staff/review-scanner/status — query จริงบน H2 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:review-scanner-status-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:course-sort-schema.sql",
        "spring.jpa.properties.hibernate.hbm2ddl.import_files=/review-scans-checks.sql",
        "review-scanner.retry.enabled=false",
        "typhoon.api-key=test-key",
        "typhoon.model="
})
class ReviewScannerStatusIntegrationTest {

    private static final String STAFF_EMAIL = "status.staff@ad.sit.kmutt.ac.th";

    @Autowired private ReviewScannerStatusService statusService;
    @Autowired private ReviewRepository reviewRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private int sequence;

    @BeforeEach
    void seedStaff() {
        User staff = newUser(UserRole.staff);
        staff.setEmail(STAFF_EMAIL);
        userRepository.save(staff);
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM review_scans");
        jdbcTemplate.update("DELETE FROM reviews");
        jdbcTemplate.update("DELETE FROM users");
        jdbcTemplate.update("DELETE FROM courses");
    }

    @Test
    void emptySystemIsOkWithDefaultModel() {
        ReviewScannerStatusDto status = statusService.getStatus(STAFF_EMAIL);

        assertEquals("OK", status.state());
        assertTrue(status.configured());
        assertEquals("typhoon-v2.5-30b-a3b-instruct", status.model());
        assertNull(status.lastSuccessAt());
        assertEquals(0, status.pendingCount());
        assertNull(status.oldestPendingMinutes());
        assertEquals(new ReviewScannerStatusDto.ScanCounts(0, 0, 0), status.lastHour());
        assertTrue(status.errorsLastHour().isEmpty());
        assertNotNull(status.checkedAt());
    }

    @Test
    void countsLastHourOnlyAndGroupsErrorsByCode() {
        Integer approved = seedReview(ReviewStatus.approved, 0);
        insertScan(approved, "pass", null, null, "typhoon-v2.5-30b-a3b-instruct", 5);
        insertScan(approved, "flag", "spam", "โฆษณา", "typhoon-v2.5-30b-a3b-instruct", 10);
        insertScan(approved, "error", null, "TIMEOUT", "typhoon-v2.5-30b-a3b-instruct", 20);
        insertScan(approved, "error", null, "TIMEOUT", "typhoon-v2.5-30b-a3b-instruct", 30);
        insertScan(approved, "error", "scanner_error", "HTTP_429", "typhoon-v2.5-30b-a3b-instruct", 40);
        // นอกช่วง 1 ชั่วโมง — ไม่นับ
        insertScan(approved, "error", null, "IO_ERROR", "typhoon-v2.5-30b-a3b-instruct", 90);

        ReviewScannerStatusDto status = statusService.getStatus(STAFF_EMAIL);

        assertEquals(new ReviewScannerStatusDto.ScanCounts(1, 1, 3), status.lastHour());
        assertEquals(Map.of("TIMEOUT", 2L, "HTTP_429", 1L), status.errorsLastHour());
        assertNotNull(status.lastSuccessAt());
        assertNotNull(status.lastErrorAt());
        // success 5 นาทีก่อน แต่มี error → DEGRADED (ไม่ใช่ DOWN)
        assertEquals("DEGRADED", status.state());
    }

    @Test
    void typhoonFailingWithNoSuccessIsDown() {
        Integer pending = seedReview(ReviewStatus.pending, 2);
        insertScan(pending, "pass", null, null, "typhoon-v2.5-30b-a3b-instruct", 120);
        insertScan(pending, "error", null, "HTTP_500", "typhoon-v2.5-30b-a3b-instruct", 3);

        ReviewScannerStatusDto status = statusService.getStatus(STAFF_EMAIL);

        assertEquals("DOWN", status.state());
        assertEquals(1, status.pendingCount());
    }

    @Test
    void pendingBacklogReportsOldestWait() {
        Integer older = seedReview(ReviewStatus.pending, 0);
        Integer newer = seedReview(ReviewStatus.pending, 0);
        seedReview(ReviewStatus.approved, 0);
        setCreatedAt(older, 8);
        setCreatedAt(newer, 1);

        ReviewScannerStatusDto status = statusService.getStatus(STAFF_EMAIL);

        assertEquals(2, status.pendingCount());
        assertEquals(8L, status.oldestPendingMinutes());
        assertEquals("DEGRADED", status.state());
    }

    @Test
    void passWithoutAiCallIsNotCountedAsTyphoonSuccess() {
        Integer review = seedReview(ReviewStatus.approved, 0);
        // comment ว่าง → pass โดยไม่เรียก AI (model = null)
        insertScan(review, "pass", null, null, null, 1);

        assertNull(statusService.getStatus(STAFF_EMAIL).lastSuccessAt());
    }

    @Test
    void nonStaffIsForbidden() {
        User student = userRepository.save(newUser(UserRole.student));

        StaffReviewException e = assertThrows(StaffReviewException.class,
                () -> statusService.getStatus(student.getEmail()));
        assertEquals(StaffReviewException.FORBIDDEN, e.getError());
        assertThrows(StaffReviewException.class, () -> statusService.getStatus("nobody@example.com"));
    }

    @Test
    void responseNeverContainsApiKey() {
        assertFalse(statusService.getStatus(STAFF_EMAIL).toString().contains("test-key"));
    }

    private void insertScan(Integer reviewId, String verdict, String category, String reason,
                            String model, int minutesAgo) {
        jdbcTemplate.update("""
                INSERT INTO review_scans (review_id, verdict, category, reason, model, latency_ms, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, reviewId, verdict, category, reason, model, 100, LocalDateTime.now().minusMinutes(minutesAgo));
    }

    private void setCreatedAt(Integer reviewId, int minutesAgo) {
        jdbcTemplate.update("UPDATE reviews SET created_at = ? WHERE review_id = ?",
                LocalDateTime.now().minusMinutes(minutesAgo).minusSeconds(5), reviewId);
    }

    private Integer seedReview(ReviewStatus status, int attempts) {
        Course course = saveCourse();
        User user = userRepository.save(newUser(UserRole.student));
        Review review = new Review();
        review.setUserId(user.getId());
        review.setCourse(course);
        review.setOverallRating(4);
        review.setDifficultyRating(3);
        review.setWorkloadRating(3);
        review.setComment("เนื้อหาดี");
        review.setStatus(status);
        review.setScanAttempts(attempts);
        return reviewRepository.save(review).getReviewId();
    }

    private Course saveCourse() {
        LocalDateTime now = LocalDateTime.now();
        Course course = new Course();
        course.setCourseCode("STS" + (++sequence));
        course.setNameTh("วิชาทดสอบ");
        course.setNameEn("Test course");
        course.setCredits(3);
        course.setIsActive(true);
        course.setCreatedAt(now);
        course.setUpdatedAt(now);
        return courseRepository.save(course);
    }

    private User newUser(UserRole role) {
        User user = new User();
        user.setEmail("s" + (++sequence) + "@example.com");
        user.setFirstName("Test");
        user.setLastName("User");
        user.setDisplayName("Tester" + sequence);
        user.setRole(role);
        return user;
    }
}
