// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.openpnp.gui.twin.TwinPoseFeed.Snapshot;
import org.openpnp.gui.twin.TwinPoseFeed.Status;

/** Replays serial events with an explicit clock. No hardware, machine threads or port access. */
class TwinPoseSourceTest {
    private static final String ZERO = "X:0.00 Y:0.00 Z:0.00 A:0.00 B:0.00";
    private static final String REPORT = "X:217.18 Y:146.30 Z:31.50 A:0.00 B:0.00 "
            + "Count X:69498 Y:46816 Z:1260 A:0 B:0";
    private final AtomicLong clock = new AtomicLong();
    private final TwinPoseSource source = new TwinPoseSource(clock::get);

    private void command(String command, String report) {
        long token = source.sending(command);
        if (report != null) {
            source.received(report);
            source.reported(report);
        }
        source.received("ok");
        source.completed(token, "ok");
    }

    private void home(String report) {
        source.beginHome();
        command("M204 S1000", null);
        command("G28 ; Home all axes", report);
        source.endDriverHome();
        source.machineHomed(true);
    }

    private void unknown(Status expected) {
        Snapshot pose = source.snapshot();
        assertEquals(expected, pose.status);
        assertFalse(pose.isKnown());
        for (double value : new double[] {pose.x, pose.y, pose.z, pose.a, pose.b}) {
            assertTrue(Double.isNaN(value));
        }
    }

    @Test
    void zeroOrStartupReportNeverEstablishesHoming() {
        source.open();
        command("M114", ZERO);
        source.machineHomed(true);
        unknown(Status.UNHOMED);
        source.beginHome();
        command("G28", REPORT);
        source.endDriverHome();
        unknown(Status.UNHOMED);
        source.machineHomed(true);
        Snapshot pose = source.snapshot();
        assertTrue(pose.isKnown());
        assertEquals(217.18, pose.x);
        assertEquals(146.30, pose.y);
        assertEquals(31.5, pose.z);
        source.machineHomed(false);
        unknown(Status.UNHOMED);
    }

    @Test
    void noPositionFromAcknowledgmentOrProjectedTargets() {
        source.open();
        home(null);
        unknown(Status.WAITING);
        command("G1 X17.42", null);
        command("M114", REPORT);
        unknown(Status.MOVING);
        command("M400", null);
        unknown(Status.WAITING);
        command("M114 ; get position", REPORT);
        assertTrue(source.snapshot().isKnown());
        command("G92 X0 Y0", null);
        unknown(Status.WAITING);
        command("G92 X0 Y0", ZERO);
        assertTrue(source.snapshot().isKnown());
        assertEquals(0.0, source.snapshot().x);
    }

    @Test
    void expirationUsesReceiveTimeAndNeverRevivesOldCoordinates() {
        source.open();
        home(REPORT);
        clock.set(TimeUnit.MILLISECONDS.toNanos(TwinPoseSource.MAX_AGE_MS - 1));
        assertTrue(source.snapshot().isKnown());
        command("M150 P255", null);
        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(1));
        unknown(Status.STALE);
        command("M400", null);
        unknown(Status.STALE);
        command("M114", ZERO);
        assertEquals(0L, source.snapshot().ageMillis);
        source.beginHome();
        unknown(Status.UNHOMED);
    }

    @Test
    void invalidReportsAndBoundsDoNotFallBackToPreviousPose() {
        source.open();
        for (String line : new String[] {"X:2.4", ZERO.replace("Y:0.00", "Y:NaN"),
                ZERO.replace("Z:0.00", "Z:120.50"), ZERO + " B:30.0", "echo:" + REPORT}) {
            home(REPORT);
            command("M114", line);
            unknown(Status.FAULT);
        }
    }

    @Test
    void resetsDisconnectsAndDelayedAcksInvalidateTheSession() {
        source.open();
        for (String reset : new String[] {"start", "Error: Homing failed", "!!", "echo:Marlin 2.1"}) {
            home(REPORT);
            source.received(reset);
            command("M114", REPORT);
            unknown(Status.FAULT);
        }
        home(REPORT);
        long old = source.sending("M114");
        source.received(REPORT);
        source.reported(REPORT);
        source.invalidate();
        source.received("ok");
        source.completed(old, "ok");
        unknown(Status.UNHOMED);
        home(REPORT);
        source.completed(source.sending("M400"), null);
        unknown(Status.FAULT);
        home(REPORT);
        command("M84", null);
        unknown(Status.FAULT);
    }

    @Test
    void ignoresUnsolicitedAndDuplicateReports() {
        source.open();
        home(REPORT);
        source.received(ZERO);
        unknown(Status.FAULT);
        home(REPORT);
        command("M106", REPORT);
        unknown(Status.FAULT);
        home(REPORT);
        long token = source.sending("M114");
        source.received(ZERO);
        source.reported(ZERO);
        source.received(REPORT);
        source.received("ok");
        source.completed(token, "ok");
        unknown(Status.FAULT);
    }

    @Test
    void releaseAndReattachRequireFreshHoming() {
        assertFalse(source.isActive());
        source.open();
        home(REPORT);
        source.release();
        unknown(Status.CLOSED);
        assertFalse(source.isActive());
        source.open();
        source.machineHomed(true);
        command("M114", REPORT);
        unknown(Status.UNHOMED);
        command("G28", REPORT);
        unknown(Status.FAULT);
    }

    @Test
    void unsupportedMachineAndCloseStayUnknown() {
        TwinPoseFeed feed = TwinPoseFeed.observe(null);
        assertEquals(Status.UNSUPPORTED, feed.latest().status);
        feed.close();
        assertEquals(Status.CLOSED, feed.latest().status);
        assertFalse(feed.latest().isKnown());
    }

    @Test
    void unexpectedAckCannotKeepOrReanimateConfirmedPose() {
        source.open();
        home(REPORT);
        long session = source.session();
        source.received("ok");
        unknown(Status.FAULT);
        assertTrue(source.session() != session);
        command("M114", REPORT);
        unknown(Status.FAULT);
    }

    @Test
    void crosshairUsesFeedbackAndRejectsBusyOrReplacedSamples() {
        source.open();
        home(REPORT);
        Snapshot before = source.snapshot();
        org.openpnp.model.Location offset = new org.openpnp.model.Location(
                org.openpnp.model.LengthUnit.Millimeters, 0, 0, 0, 0);
        org.openpnp.model.Location close = offset.derive(217.20, 146.30, null, null);
        assertEquals(217.18, StudioBridge.confirmedPoint(before, before, false, close, offset)[0]);
        assertTrue(StudioBridge.confirmedPoint(before, before, true, close, offset) == null);
        assertTrue(StudioBridge.confirmedPoint(before, before, false, offset, offset) == null);
        command("M114", REPORT);
        assertTrue(StudioBridge.confirmedPoint(before, source.snapshot(), false, close, offset) == null);
        clock.set(TimeUnit.SECONDS.toNanos(2));
        assertTrue(StudioBridge.confirmedPoint(before, source.snapshot(), false, close, offset) == null);
    }

    @Test
    void calibrationRejectsMissingAndSwappedGeometry() {
        assertTrue(StudioProfile.reversed(0, 63, 63, 0));
        assertTrue(StudioProfile.reversed(63, 0, 0, 63));
        assertFalse(StudioProfile.reversed(0, 0, 63, 63));
        assertFalse(StudioProfile.reversed(0, 63, 0, 63));
        assertFalse(StudioProfile.reversed(0, 63, Double.NaN, 63));
        StudioProfile p = new StudioProfile();
        p.primary = MachineSceneModel.PRIMARY;
        p.bottom = MachineSceneModel.BOTTOM;
        assertTrue(p.calibration().contains("次片未设置"));
        p.secondary = new double[]{218, 105, 5.7};
        assertTrue(p.calibration().contains("投影在两片之间"));
        p.secondary = new double[]{218, 220, 5.7};
        assertTrue(p.calibration().contains("不在两片之间"));
        // Hardware fork main, 64cf68d. Projection onto the segment by itself passes.
        p.primary = new double[]{37.366, 110.042, 31.5};
        p.secondary = new double[]{63.736, 109.892, 31.5};
        p.bottom = new double[]{38.376, 154.632, 4};
        assertTrue(p.incompatibleLayout());
    }
}
