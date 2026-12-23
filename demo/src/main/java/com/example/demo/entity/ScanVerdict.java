package com.example.demo.entity;

// ตัวเล็กตั้งใจ: ต้องตรงกับ CHECK constraint ของ review_scans.verdict ('pass','flag','error')
public enum ScanVerdict {
    pass,
    flag,
    error
}
