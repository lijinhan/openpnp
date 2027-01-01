// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.lan;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Codes and authenticated browsers are scoped to a single server lifetime. */
final class LanSessions {
    private static final class Session {
        final InetAddress peer;
        final long issued;

        Session(InetAddress peer, long issued) {
            this.peer = peer;
            this.issued = issued;
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Session> browsers = new HashMap<>();
    private final LongSupplier clock;
    private String code;
    private long generated;
    private int attempts;

    LanSessions(LongSupplier clock) {
        this.clock = clock;
    }

    synchronized String issue() {
        code = String.format(Locale.ROOT, "%04d%04d", random.nextInt(10000), random.nextInt(10000));
        generated = clock.getAsLong();
        attempts = 5;
        return code;
    }

    synchronized String current() {
        if (clock.getAsLong() - generated >= TimeUnit.MINUTES.toNanos(5) || attempts <= 0) {
            code = null;
        }
        return code;
    }

    synchronized String pair(InetAddress peer, String input) {
        if (current() == null || size() >= 8) {
            return null;
        }
        attempts--;
        if (!MessageDigest.isEqual(code.getBytes(StandardCharsets.UTF_8), input.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        code = null;
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        browsers.put(token, new Session(peer, clock.getAsLong()));
        return token;
    }

    synchronized int size() {
        long now = clock.getAsLong();
        browsers.values().removeIf(s -> now - s.issued >= TimeUnit.HOURS.toNanos(8));
        return browsers.size();
    }

    synchronized boolean valid(InetAddress peer, String token) {
        size();
        Session s = browsers.get(token);
        return s != null && s.peer.equals(peer);
    }

    synchronized void logout(String token) {
        browsers.remove(token);
    }

    synchronized void revoke() {
        browsers.clear();
        code = null;
    }
}
