package com.example.demo.dtos;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * SCRUM-295: สถานะ AI Scanner สำหรับ Staff — ไม่มี API key / ข้อความรีวิว / ข้อมูลส่วนตัว
 * state: OK | DEGRADED | DOWN | NOT_CONFIGURED
 */
public record ReviewScannerStatusDto(
        String state,
        boolean configured,
        String model,
        OffsetDateTime lastSuccessAt,
        OffsetDateTime lastErrorAt,
        ScanCounts lastHour,
        Map<String, Long> errorsLastHour,
        long pendingCount,
        Long oldestPendingMinutes,
        OffsetDateTime checkedAt
) {
    public record ScanCounts(long pass, long flag, long error) {}
}
