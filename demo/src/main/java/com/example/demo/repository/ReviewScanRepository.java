package com.example.demo.repository;

import com.example.demo.entity.ReviewScan;
import com.example.demo.entity.ScanVerdict;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ReviewScanRepository extends JpaRepository<ReviewScan, Integer> {

    List<ReviewScan> findByReviewIdOrderByReviewScanIdAsc(Integer reviewId);

    // ---------- SCRUM-295: scanner status (ใช้ index review_scans(created_at)) ----------

    /** ครั้งล่าสุดที่ Typhoon ตอบได้จริง (model ว่าง = ไม่ได้เรียก AI เช่น comment ว่าง) */
    @Query("""
            SELECT MAX(s.createdAt) FROM ReviewScan s
            WHERE s.verdict <> :error AND s.model IS NOT NULL
            """)
    LocalDateTime findLastSuccessAt(@Param("error") ScanVerdict error);

    @Query("SELECT MAX(s.createdAt) FROM ReviewScan s WHERE s.verdict = :error")
    LocalDateTime findLastErrorAt(@Param("error") ScanVerdict error);

    @Query("""
            SELECT s.verdict AS verdict, COUNT(s) AS total
            FROM ReviewScan s
            WHERE s.createdAt >= :since
            GROUP BY s.verdict
            """)
    List<VerdictCountView> countByVerdictSince(@Param("since") LocalDateTime since);

    /** reason ของแถว error เป็นรหัสสั้น (TIMEOUT, HTTP_429, NOT_CONFIGURED ...) ไม่มีข้อความรีวิว */
    @Query("""
            SELECT s.reason AS code, COUNT(s) AS total
            FROM ReviewScan s
            WHERE s.verdict = :error AND s.createdAt >= :since
            GROUP BY s.reason
            """)
    List<ErrorCountView> countErrorsByCodeSince(@Param("error") ScanVerdict error,
                                                @Param("since") LocalDateTime since);

    interface VerdictCountView {
        ScanVerdict getVerdict();
        Long getTotal();
    }

    interface ErrorCountView {
        String getCode();
        Long getTotal();
    }
}
