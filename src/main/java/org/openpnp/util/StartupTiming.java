// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.util;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Opt-in, one-shot startup timeline. Call sites use fixed stage names only.
 * Defer output until the last timestamp, so console and log rendering do not
 * contribute to the interval being measured. Never read user or machine data.
 */
public final class StartupTiming {
    private static final String PAINT = "frame.firstPaint";
    private static final String SCRIPT = "app.startupScript";
    private static final String FAILED = "app.startupFailed";
    private static volatile StartupTiming active;

    private final long start;
    private final List<String> stages = new ArrayList<>(48);
    private final List<Long> times = new ArrayList<>(48);
    private boolean painted;
    private boolean scripted;
    private boolean finished;

    StartupTiming(long start) {
        this.start = start;
    }

    public static void begin() {
        if (Boolean.getBoolean("openpnp.startupTiming")) {
            active = new StartupTiming(System.nanoTime());
        }
    }

    public static void mark(String stage) {
        StartupTiming session = active;
        if (session != null && session.record(stage, System.nanoTime())) {
            active = null;
            // Main.configureLogging routes stdout to the regular OpenPnP log.
            session.report(System.out::println);
        }
    }

    public static void firstPaint() {
        mark(PAINT);
    }

    public static void scriptComplete() {
        mark(SCRIPT);
    }

    public static void failed() {
        mark(FAILED);
    }

    // The main thread hands off to the EDT. A modal startup script may run
    // a nested event loop and allow several paints before the script returns.
    synchronized boolean record(String stage, long now) {
        if (finished || (painted && PAINT.equals(stage))) {
            return false;
        }
        painted |= PAINT.equals(stage);
        scripted |= SCRIPT.equals(stage);
        stages.add(stage);
        times.add(now);
        finished = (painted && scripted) || FAILED.equals(stage);
        return finished;
    }

    void report(Consumer<String> output) {
        long previous = start;
        for (int i = 0; i < stages.size(); i++) {
            long now = times.get(i);
            output.accept("[startup] stage=" + stages.get(i) + " delta_us=" + (now - previous) / 1000L
                    + " total_us=" + (now - start) / 1000L);
            previous = now;
        }
    }
}
