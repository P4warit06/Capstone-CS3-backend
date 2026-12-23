package com.example.demo.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * SCRUM-299: ประวัติการตรวจรีวิวด้วย AI 1 แถวต่อ 1 ครั้ง
 * เก็บแค่ผลสรุป — ห้ามเก็บ prompt / response ดิบ หรือข้อมูลส่วนตัว
 * CHECK ใน DB: pass → category null, flag → spam/profanity/off_topic/personal_attack,
 * error → null หรือ scanner_error
 */
@Getter
@Setter
@Entity
@Table(name = "review_scans")
public class ReviewScan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "review_scan_id")
    private Integer reviewScanId;

    @Column(name = "review_id", nullable = false)
    private Integer reviewId;

    // varchar + CHECK ใน DB (ไม่ใช่ enum type ของ PostgreSQL)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private ScanVerdict verdict;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 30)
    private ScanCategory category;

    @Column(length = 300)
    private String reason;

    @Column(length = 100)
    private String model;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public ReviewScan() {}
}
