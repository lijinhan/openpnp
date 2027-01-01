// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.openpnp.gui.twin.TwinPoseFeed.Snapshot;
import org.openpnp.gui.twin.TwinPoseFeed.Status;
import org.openpnp.machine.reference.ReferenceMachine;
import org.openpnp.machine.reference.driver.GcodeDriver;

/**
 * Passive observer for a single synchronous serial driver. No UI callbacks,
 * machine access or I/O on the serial path. All state is guarded by this object.
 * Driver retains this source, never the Swing panel. Closed sources ignore traffic.
 */
public final class TwinPoseSource {
    static final long MAX_AGE_MS = 2000;
    private static final String NUMBER = "(-?\\d{1,6}\\.\\d{1,9})";
    private static final Pattern REPORT = Pattern.compile("X:" + NUMBER + "\\s*Y:" + NUMBER
            + "\\s*Z:" + NUMBER + "\\s*A:" + NUMBER + "\\s*B:" + NUMBER
            + "(?:\\s+Count\\s+X:-?\\d+\\s+Y:-?\\d+\\s+Z:-?\\d+\\s+A:-?\\d+\\s+B:-?\\d+)?");
    private static final Pattern CODE = Pattern.compile("^([GM]\\d+)(?=\\s|[A-Z]|$)");
    private static final Pattern ERROR = Pattern.compile(
            "^(?:start\\b|error\\b|!!|alarm\\b|fatal\\b|resend\\b|rs\\s|"
            + "echo:\\s*(?:marlin\\b|power[- ]?up\\b|reset\\b|busy: paused|unknown command)|"
            + ".*(?:homing failed|printer halted|kill\\(\\) called|emergency stop|resetting))",
            Pattern.CASE_INSENSITIVE);

    private final LongSupplier clock;
    private volatile int observers;
    private long generation, session, sampleSequence;
    private String pending;
    private boolean homing, homeAcknowledged, driverHomed, machineHomed, moving, fault, ackSeen;
    private double[] candidate, sample;
    private long candidateTime, sampleTime;

    public TwinPoseSource() {
        this(System::nanoTime);
    }

    TwinPoseSource(LongSupplier clock) {
        this.clock = clock;
    }

    public TwinPoseFeed observe(ReferenceMachine machine, GcodeDriver driver) {
        return new TwinPoseFeed(machine, driver, this);
    }

    public boolean isActive() {
        return observers > 0;
    }

    synchronized void open() {
        if (++observers == 1) {
            invalidate();
        }
    }

    synchronized void release() {
        if (--observers == 0) {
            invalidate();
        }
    }

    synchronized long session() {
        return session;
    }

    public synchronized void invalidate() {
        session++;
        generation++;
        pending = null;
        ackSeen = false;
        candidate = sample = null;
        homing = homeAcknowledged = driverHomed = machineHomed = moving = fault = false;
    }

    public synchronized void failed() {
        invalidate();
        fault = true;
    }

    public synchronized void beginHome() {
        invalidate();
        homing = observers > 0;
    }

    public synchronized void endDriverHome() {
        driverHomed = homing && homeAcknowledged && !fault;
        homing = false;
    }

    synchronized void machineHomed(boolean homed) {
        if (!homed) {
            invalidate();
        }
        else {
            machineHomed = driverHomed && homeAcknowledged && !fault;
        }
    }

    /** After preprocessing, before writing. Never interpret a target as feedback. */
    public synchronized long sending(String command) {
        if (observers == 0) {
            return 0;
        }
        if (pending != null || command == null || command.length() > 4096) {
            failed();
            return 0;
        }
        int comment = command.indexOf(';');
        String text = (comment < 0 ? command : command.substring(0, comment)).trim().toUpperCase(Locale.ROOT);
        if (text.isEmpty()) {
            return 0;
        }
        Matcher match = CODE.matcher(text);
        if (!match.find()) {
            failed();
            return 0;
        }
        String code = match.group(1);
        switch (code) {
            case "G28":
                if (!homing || !"G28".equals(text)) {
                    failed();
                    return 0;
                }
                homeAcknowledged = false;
                sample = null;
                break;
            case "G0":
            case "G1":
                moving = true;
                sample = null;
                break;
            case "M114":
                if (!"M114".equals(text)) {
                    failed();
                    return 0;
                }
                // fall through
            case "G92":
                sample = null;
                break;
            case "M400":
                if (!"M400".equals(text)) {
                    failed();
                    return 0;
                }
                break;
            case "G4":
            case "G21":
            case "G90":
            case "M105":
            case "M106":
            case "M107":
            case "M115":
            case "M150":
            case "M204":
            case "M260":
            case "M261":
            case "M485":
                break;
            default:
                // Includes reset, motor release, emergency stop and unknown movement modes.
                failed();
                return 0;
        }
        pending = code;
        ackSeen = false;
        candidate = null;
        return ++generation;
    }

    public synchronized void received(String line) {
        if (observers == 0 || line == null) {
            return;
        }
        if (line.length() > 4096 || ERROR.matcher(line).find()) {
            failed();
        }
        else if (line.equals("ok") || line.startsWith("ok ")) {
            if (pending == null ? homeAcknowledged : ackSeen) {
                failed();
            }
            else {
                ackSeen = true;
            }
        }
        else if (line.startsWith("X:")) {
            // A partial, unsolicited or duplicate position cannot replace a good one.
            if (candidate != null || ackSeen || !isPositionCommand() || !REPORT.matcher(line).matches()) {
                failed();
            }
        }
    }

    private boolean isPositionCommand() {
        return "G28".equals(pending) || "G92".equals(pending) || "M114".equals(pending);
    }

    /** Called only for a position line recognized by OpenPnP with no pending motion. */
    public synchronized void reported(String line) {
        if (observers == 0 || fault) {
            return;
        }
        if (ackSeen || !isPositionCommand() || line == null || line.length() > 512) {
            failed();
            return;
        }
        if (!("G28".equals(pending) && homing)
                && !(("G92".equals(pending) || "M114".equals(pending)) && homeAcknowledged && !moving)) {
            return;
        }
        Matcher match = REPORT.matcher(line);
        if (!match.matches() || candidate != null) {
            failed();
            return;
        }
        double[] values = new double[5];
        try {
            for (int i = 0; i < values.length; i++) {
                values[i] = Double.parseDouble(match.group(i + 1));
            }
        }
        catch (NumberFormatException malformed) {
            failed();
            return;
        }
        // Conservative bounds for the v4.1 viewer. Never clip an unexpected report
        // into a plausible position, especially after an offset or profile change.
        if (values[0] < 0 || values[0] > 433 || values[1] < 0 || values[1] > 487
                || values[2] < 0 || values[2] > 63 || Math.abs(values[3]) > 200 || Math.abs(values[4]) > 200) {
            failed();
            return;
        }
        candidateTime = clock.getAsLong();
        candidate = values;
    }

    /** The sender's actual matching acknowledgment, not a timer or an arbitrary OK. */
    public synchronized void completed(long token, String ack) {
        if (token == 0 || generation != token || pending == null) {
            return;
        }
        if (!ackSeen || ack == null || !(ack.equals("ok") || ack.startsWith("ok "))) {
            failed();
            return;
        }
        if ("G28".equals(pending)) {
            homeAcknowledged = homing;
            moving = false;
        }
        else if ("M400".equals(pending)) {
            moving = false;
        }
        if (candidate != null) {
            sample = candidate;
            sampleTime = candidateTime;
            sampleSequence = token;
        }
        candidate = null;
        pending = null;
    }

    synchronized Snapshot snapshot() {
        if (observers == 0) {
            return Snapshot.unknown(Status.CLOSED);
        }
        if (fault) {
            return Snapshot.unknown(Status.FAULT);
        }
        if (!machineHomed) {
            return Snapshot.unknown(Status.UNHOMED);
        }
        if (moving) {
            return Snapshot.unknown(Status.MOVING);
        }
        if (sample == null) {
            return Snapshot.unknown(Status.WAITING);
        }
        long elapsed = clock.getAsLong() - sampleTime;
        long age = TimeUnit.NANOSECONDS.toMillis(elapsed);
        if (elapsed < 0 || age >= MAX_AGE_MS) {
            return new Snapshot(Status.STALE, age, null);
        }
        return new Snapshot(Status.CONFIRMED, age, sample, sampleSequence);
    }
}
