package com.example.demo.entity;

// Lowercase on purpose: values must match the PostgreSQL enum "review_status" exactly
// pending / flagged เผื่อ AI Scanner — หน้าเว็บแสดงเฉพาะ approved
public enum ReviewStatus {
    pending,
    approved,
    flagged,
    hidden,
    deleted;

    /** สถานะเดียวที่ Student / Guest เห็น และนับในคะแนนเฉลี่ย / จำนวนรีวิว — ใช้ค่านี้ทุกที่ ห้าม hardcode */
    public static final ReviewStatus VISIBLE_TO_STUDENTS = approved;
}
