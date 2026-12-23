package com.example.demo.repository;

import com.example.demo.entity.Review;
import com.example.demo.entity.ReviewStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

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
