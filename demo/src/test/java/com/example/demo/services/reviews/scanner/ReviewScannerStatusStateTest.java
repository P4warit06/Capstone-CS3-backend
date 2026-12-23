package com.example.demo.services.reviews.scanner;

import com.example.demo.services.reviews.scanner.ReviewScannerStatusService.State;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** SCRUM-295: กติกาตัดสิน state ของ AI Scanner */
class ReviewScannerStatusStateTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 23, 12, 0);

    private static LocalDateTime minutesAgo(int minutes) {
        return NOW.minusMinutes(minutes);
    }

    @Test
    void missingKeyIsNotConfigured() {
        assertEquals(State.NOT_CONFIGURED,
                ReviewScannerStatusService.decideState(false, NOW, minutesAgo(1), null, 0, 0, null));
    }

    @Test
    void idleScannerWithNoTrafficIsOk() {
        assertEquals(State.OK,
                ReviewScannerStatusService.decideState(true, NOW, null, null, 0, 0, null));
    }

    @Test
    void recentSuccessAndShortQueueIsOk() {
        assertEquals(State.OK,
                ReviewScannerStatusService.decideState(true, NOW, minutesAgo(1), null, 0, 2, minutesAgo(1)));
    }

    @Test
    void errorsInLastHourWithRecentSuccessIsDegraded() {
        assertEquals(State.DEGRADED,
                ReviewScannerStatusService.decideState(true, NOW, minutesAgo(1), minutesAgo(3), 2, 0, null));
    }

    @Test
    void reviewWaitingOverFiveMinutesIsDegraded() {
        assertEquals(State.DEGRADED,
                ReviewScannerStatusService.decideState(true, NOW, minutesAgo(2), null, 0, 1, minutesAgo(6)));
    }

    @Test
    void recentErrorsAndNoSuccessForFifteenMinutesIsDown() {
        assertEquals(State.DOWN,
                ReviewScannerStatusService.decideState(true, NOW, minutesAgo(40), minutesAgo(2), 5, 0, null));
        assertEquals(State.DOWN,
                ReviewScannerStatusService.decideState(true, NOW, null, minutesAgo(2), 1, 0, null));
    }

    @Test
    void stuckQueueAndNoSuccessIsDownEvenWithoutErrors() {
        // เช่น retry job / thread pool ไม่ทำงาน
        assertEquals(State.DOWN,
                ReviewScannerStatusService.decideState(true, NOW, minutesAgo(30), null, 0, 3, minutesAgo(20)));
    }

    @Test
    void oldErrorsOnlyAreDegradedNotDown() {
        assertEquals(State.DEGRADED,
                ReviewScannerStatusService.decideState(true, NOW, minutesAgo(50), minutesAgo(40), 3, 0, null));
    }
}
