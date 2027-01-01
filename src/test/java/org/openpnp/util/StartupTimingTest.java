// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StartupTimingTest {
    @Test
    void recordsConsecutiveAndTotalMicrosecondsWithoutDoubleCounting() {
        StartupTiming timer = new StartupTiming(1_000L);
        assertFalse(timer.record("app.frameBuilt", 12_000L));
        assertFalse(timer.record("app.startupScript", 19_000L));
        assertTrue(timer.record("frame.firstPaint", 23_000L));
        assertFalse(timer.record("frame.firstPaint", 99_000L));
        List<String> result = new ArrayList<>();
        timer.report(result::add);
        assertEquals(List.of(
                "[startup] stage=app.frameBuilt delta_us=11 total_us=11",
                "[startup] stage=app.startupScript delta_us=7 total_us=18",
                "[startup] stage=frame.firstPaint delta_us=4 total_us=22"), result);
    }

    @Test
    void modalScriptMayAllowPaintingBeforeItReturns() {
        StartupTiming timer = new StartupTiming(0L);
        assertFalse(timer.record("frame.firstPaint", 9_000L));
        assertFalse(timer.record("frame.firstPaint", 11_000L));
        assertTrue(timer.record("app.startupScript", 18_000L));
        List<String> result = new ArrayList<>();
        timer.report(result::add);
        assertEquals(2, result.size());
        assertEquals("[startup] stage=app.startupScript delta_us=9 total_us=18", result.get(1));
    }

    @Test
    void failureProducesOnePartialReportWithoutWaitingForPaint() {
        StartupTiming timer = new StartupTiming(-1_000L);
        assertTrue(timer.record("app.startupFailed", 2_000L));
        assertFalse(timer.record("app.startupFailed", 3_000L));
        assertFalse(timer.record("config.begin", 4_000L));
        List<String> result = new ArrayList<>();
        timer.report(result::add);
        assertEquals(List.of("[startup] stage=app.startupFailed delta_us=3 total_us=3"), result);
    }
}
