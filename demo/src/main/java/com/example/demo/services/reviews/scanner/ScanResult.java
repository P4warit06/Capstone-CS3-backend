package com.example.demo.services.reviews.scanner;

import com.example.demo.entity.ScanCategory;
import com.example.demo.entity.ScanVerdict;

/**
 * ผลตรวจ 1 ครั้ง — เก็บแค่ verdict / category / reason สั้นๆ ห้ามเก็บ prompt / response ดิบ
 * error: reason เป็นรหัสสั้น (เช่น TIMEOUT, HTTP_429) ไม่ใช่ข้อความจาก API
 */
public record ScanResult(ScanVerdict verdict, ScanCategory category, String reason, String model, Integer latencyMs) {

    public static ScanResult error(String code, String model, Integer latencyMs) {
        // category = null: scanner_error ใส่เฉพาะครั้งที่ล้มเหลวครบ 3 ครั้ง (ตาม CHECK ของ DB)
        return new ScanResult(ScanVerdict.error, null, code, model, latencyMs);
    }

    public boolean isError() {
        return verdict == ScanVerdict.error;
    }
}
