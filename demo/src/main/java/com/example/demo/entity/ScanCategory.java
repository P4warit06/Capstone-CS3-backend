package com.example.demo.entity;

// ตัวเล็กตั้งใจ: ต้องตรงกับ CHECK constraint ของ review_scans.category
public enum ScanCategory {
    spam,
    profanity,
    off_topic,
    personal_attack,
    /** ใช้ภายในระบบเท่านั้น (AI เรียกไม่สำเร็จ) — AI ตอบค่านี้มาเองไม่ได้ */
    scanner_error
}
