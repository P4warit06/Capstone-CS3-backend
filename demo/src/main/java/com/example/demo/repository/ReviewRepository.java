package com.example.demo.repository;

import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReviewRepository extends JpaRepository<Review, Integer> {

    @Query("""
            SELECT r.course.courseId AS courseId,
                   COUNT(r) AS reviewCount,
                   AVG(r.overallRating) AS averageRating
            FROM Review r
            WHERE r.course.courseId IN :courseIds AND r.status IN :statuses
            GROUP BY r.course.courseId
            """)
    List<CourseReviewStatsView> getStatsByCourseIds(@Param("courseIds") List<Integer> courseIds,
                                                    @Param("statuses") List<ReviewStatus> statuses);

    interface CourseReviewStatsView {
        Integer getCourseId();
        Long getReviewCount();
        Double getAverageRating();
    }

    // Course averages and counts use the statuses included in public course statistics.
    @Query("""
            SELECT AVG(r.overallRating)
            FROM Review r
            WHERE r.course.courseId = :courseId AND r.status IN :statuses
            """)
    Double getAverageRatingByCourseId(
            @Param("courseId") Integer courseId, @Param("statuses") List<ReviewStatus> statuses);

    @EntityGraph(attributePaths = "user")
    Page<Review> findByCourse_CourseIdAndStatus(Integer courseId, ReviewStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    Page<Review> findByCourse_CourseIdAndStatusIn(
            Integer courseId, List<ReviewStatus> statuses, Pageable pageable);

    boolean existsByUserIdAndCourse_CourseId(Integer userId, Integer courseId);

    @EntityGraph(attributePaths = "user")
    Optional<Review> findByUserIdAndCourse_CourseId(Integer userId, Integer courseId);

    @EntityGraph(attributePaths = {"course", "user"})
    List<Review> findByUserIdOrderByCreatedAtDescReviewIdDesc(Integer userId);

    @EntityGraph(attributePaths = {"user", "course", "moderatedBy"})
    @Query("SELECT r FROM Review r")
    Page<Review> findAllForStaff(Pageable pageable);

    @EntityGraph(attributePaths = {"user", "course", "moderatedBy"})
    Page<Review> findByStatus(ReviewStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "course", "moderatedBy"})
    Page<Review> findByCourse_CourseCode(String courseCode, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "course", "moderatedBy"})
    Page<Review> findByStatusAndCourse_CourseCode(ReviewStatus status, String courseCode, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Review r WHERE r.reviewId = :reviewId")
    Optional<Review> findByIdForUpdate(@Param("reviewId") Integer reviewId);

    // ---------- SCRUM-299: AI Scanner ----------

    /** โหลดรีวิว + วิชาในครั้งเดียว สำหรับส่งให้ AI ตรวจ */
    @Query("SELECT r FROM Review r JOIN FETCH r.course WHERE r.reviewId = :reviewId")
    Optional<Review> findWithCourseById(@Param("reviewId") Integer reviewId);

    /**
     * เปลี่ยนสถานะจากผล AI — เฉพาะรีวิวที่ยัง pending เท่านั้น (กันชนกับ Staff / ผู้เขียนแก้ไข)
     * คืนจำนวนแถวที่เปลี่ยน: 0 = รีวิวไม่ได้ pending แล้ว ไม่ทำอะไร
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Review r
            SET r.status = :newStatus,
                r.scanAttempts = r.scanAttempts + 1,
                r.moderationReason = :reason,
                r.updatedAt = :now
            WHERE r.reviewId = :reviewId AND r.status = :expected
            """)
    int updateStatusIfCurrent(@Param("reviewId") Integer reviewId,
                              @Param("expected") ReviewStatus expected,
                              @Param("newStatus") ReviewStatus newStatus,
                              @Param("reason") String reason,
                              @Param("now") LocalDateTime now);

    /** AI error: ยัง pending แต่นับครั้งเพิ่ม (bump updated_at ให้ retry job รอรอบถัดไป) */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Review r
            SET r.scanAttempts = r.scanAttempts + 1,
                r.updatedAt = :now
            WHERE r.reviewId = :reviewId AND r.status = :expected
            """)
    int incrementScanAttemptsIfCurrent(@Param("reviewId") Integer reviewId,
                                       @Param("expected") ReviewStatus expected,
                                       @Param("now") LocalDateTime now);

    /**
     * ใช้ต่อจาก increment ใน transaction เดียวกัน (row ถูก lock อยู่แล้ว):
     * ตรวจไม่สำเร็จครบ maxAttempts → flagged ให้ Staff ดู (ไม่ approve เองตอน AI ล่ม)
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Review r
            SET r.status = :flagged,
                r.moderationReason = :reason,
                r.updatedAt = :now
            WHERE r.reviewId = :reviewId AND r.status = :expected AND r.scanAttempts >= :maxAttempts
            """)
    int flagIfScanAttemptsExhausted(@Param("reviewId") Integer reviewId,
                                    @Param("expected") ReviewStatus expected,
                                    @Param("flagged") ReviewStatus flagged,
                                    @Param("maxAttempts") int maxAttempts,
                                    @Param("reason") String reason,
                                    @Param("now") LocalDateTime now);

    /** SCRUM-295 scanner status: จำนวนรีวิวที่รอ AI + เวลาส่งของรีวิวที่รอนานสุด */
    @Query("""
            SELECT COUNT(r) AS pendingCount, MIN(r.createdAt) AS oldestCreatedAt
            FROM Review r
            WHERE r.status = :status
            """)
    PendingBacklogView getPendingBacklog(@Param("status") ReviewStatus status);

    interface PendingBacklogView {
        Long getPendingCount();
        LocalDateTime getOldestCreatedAt();
    }

    /**
     * Retry job: id ของรีวิว pending ที่ไม่มีความเคลื่อนไหวเกิน cutoff และยังตรวจไม่ครบ
     * ใช้ partial index reviews(updated_at) WHERE status = 'pending' — ดึงแค่ id (ไม่มี N+1)
     */
    @Query("""
            SELECT r.reviewId FROM Review r
            WHERE r.status = :status AND r.updatedAt < :cutoff AND r.scanAttempts < :maxAttempts
            ORDER BY r.updatedAt ASC, r.reviewId ASC
            """)
    List<Integer> findScanRetryCandidates(@Param("status") ReviewStatus status,
                                          @Param("cutoff") LocalDateTime cutoff,
                                          @Param("maxAttempts") int maxAttempts,
                                          Pageable pageable);

    @Query("""
            SELECT COUNT(r) AS reviewCount,
                   AVG(r.overallRating) AS averageRating,
                   AVG(r.difficultyRating) AS averageDifficulty,
                   AVG(r.workloadRating) AS averageWorkload
            FROM Review r
            WHERE r.course.courseId = :courseId AND r.status IN :statuses
            """)
    ReviewStatsView getStats(
            @Param("courseId") Integer courseId, @Param("statuses") List<ReviewStatus> statuses);

    @Query("""
            SELECT r.overallRating AS rating, COUNT(r) AS total
            FROM Review r
            WHERE r.course.courseId = :courseId AND r.status IN :statuses
            GROUP BY r.overallRating
            """)
    List<RatingCountView> countByRating(
            @Param("courseId") Integer courseId, @Param("statuses") List<ReviewStatus> statuses);

    interface ReviewStatsView {
        Long getReviewCount();
        Double getAverageRating();
        Double getAverageDifficulty();
        Double getAverageWorkload();
    }

    interface RatingCountView {
        Integer getRating();
        Long getTotal();
    }
}
