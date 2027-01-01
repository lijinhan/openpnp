// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.beans.PropertyChangeListener;
import java.util.HashSet;
import java.util.Set;

import org.openpnp.machine.reference.ReferenceMachine;
import org.openpnp.machine.reference.driver.AbstractReferenceDriver.CommunicationsType;
import org.openpnp.machine.reference.driver.GcodeDriver;
import org.openpnp.model.LengthUnit;
import org.openpnp.spi.Axis;
import org.openpnp.spi.ControllerAxis;
import org.openpnp.spi.Machine;

/**
 * Read-only, opt-in view of Marlin's reported controller coordinates, not encoder
 * measurements or OpenPnP's target/tool positions. No requests or periodic tasks.
 * Open before homing. Poll latest() for each repaint and close on disposal.
 */
public final class TwinPoseFeed implements AutoCloseable {
    public enum Status {
        UNSUPPORTED, DISCONNECTED, UNHOMED, WAITING, MOVING, STALE, FAULT, CONFIRMED, CLOSED
    }

    public static final class Snapshot {
        public final Status status;
        public final double x, y, z, a, b;
        public final long ageMillis;

        final long sequence;

        Snapshot(Status status, long ageMillis, double[] axes) {
            this(status, ageMillis, axes, 0);
        }

        Snapshot(Status status, long ageMillis, double[] axes, long sequence) {
            this.sequence = sequence;
            this.status = status;
            this.ageMillis = ageMillis;
            x = axes == null ? Double.NaN : axes[0];
            y = axes == null ? Double.NaN : axes[1];
            z = axes == null ? Double.NaN : axes[2];
            a = axes == null ? Double.NaN : axes[3];
            b = axes == null ? Double.NaN : axes[4];
        }

        static Snapshot unknown(Status status) {
            return new Snapshot(status, -1, null);
        }

        public boolean isKnown() {
            return status == Status.CONFIRMED;
        }
    }

    private final ReferenceMachine machine;
    private final GcodeDriver driver;
    private final TwinPoseSource source;
    private final PropertyChangeListener homing;
    private volatile boolean closed;

    public static TwinPoseFeed observe(Machine machine) {
        if (machine instanceof ReferenceMachine && machine.getDrivers().size() == 1
                && machine.getDrivers().get(0).getClass() == GcodeDriver.class) {
            return ((GcodeDriver) machine.getDrivers().get(0)).observeTwinPose((ReferenceMachine) machine);
        }
        return new TwinPoseFeed(null, null, null);
    }

    TwinPoseFeed(ReferenceMachine machine, GcodeDriver driver, TwinPoseSource source) {
        this.machine = machine;
        this.driver = driver;
        this.source = source;
        homing = event -> source.machineHomed(Boolean.TRUE.equals(event.getNewValue()));
        if (source != null) {
            machine.addPropertyChangeListener("homed", homing);
            source.open();
        }
    }

    static boolean supported(Machine machine, GcodeDriver driver) {
        if (machine.getDrivers().size() != 1 || machine.getDrivers().get(0) != driver
                || driver.getClass() != GcodeDriver.class || driver.isInSimulationMode()
                || driver.getCommunicationsType() != CommunicationsType.serial
                || driver.getUnits() != LengthUnit.Millimeters || !driver.isUsingLetterVariables()) {
            return false;
        }
        Set<String> letters = new HashSet<>();
        for (Axis axis : machine.getAxes()) {
            if (axis instanceof ControllerAxis) {
                ControllerAxis controller = (ControllerAxis) axis;
                String letter = controller.getLetter();
                if (controller.getDriver() != driver || letter == null || !letters.add(letter)) {
                    return false;
                }
                switch (letter) {
                    case "X":
                        if (axis.getType() != Axis.Type.X) {
                            return false;
                        }
                        break;
                    case "Y":
                        if (axis.getType() != Axis.Type.Y) {
                            return false;
                        }
                        break;
                    case "Z":
                        if (axis.getType() != Axis.Type.Z) {
                            return false;
                        }
                        break;
                    case "A":
                    case "B":
                        if (axis.getType() != Axis.Type.Rotation) {
                            return false;
                        }
                        break;
                    default:
                        return false;
                }
            }
        }
        return letters.size() == 5;
    }

    void configurationChanged() {
        if (source != null) {
            source.invalidate();
        }
    }

    long session() {
        return source == null ? -1 : source.session();
    }

    public Snapshot latest() {
        if (closed) {
            return Snapshot.unknown(Status.CLOSED);
        }
        if (source == null) {
            return Snapshot.unknown(Status.UNSUPPORTED);
        }
        try {
            if (!supported(machine, driver)) {
                source.invalidate();
                return Snapshot.unknown(Status.UNSUPPORTED);
            }
            if (!machine.isEnabled() || !driver.hasLiveTwinConnection()) {
                source.invalidate();
                return Snapshot.unknown(Status.DISCONNECTED);
            }
            Snapshot value = source.snapshot();
            if (value.isKnown() && !machine.isHomed()) {
                return Snapshot.unknown(Status.UNHOMED);
            }
            if (value.isKnown() && driver.isMotionPending()) {
                return Snapshot.unknown(Status.MOVING);
            }
            return value;
        }
        catch (RuntimeException reconfiguring) {
            // An in-progress configuration change must never leave a previous sample visible.
            source.invalidate();
            return Snapshot.unknown(Status.FAULT);
        }
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            if (source != null) {
                source.release();
                machine.removePropertyChangeListener("homed", homing);
            }
        }
    }
}
