package com.example.demo.entity;

// Lowercase on purpose: values must match the PostgreSQL enum "review_status" exactly
// pending / flagged เผื่อ AI Scanner (ยังไม่ใช้ใน R2) — หน้าเว็บแสดงเฉพาะ approved
public enum ReviewStatus {
    pending,
    approved,
    flagged,
    hidden,
    deleted
}
