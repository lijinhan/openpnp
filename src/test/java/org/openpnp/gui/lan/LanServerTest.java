// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.lan;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LanServerTest {
    @TempDir Path temp;

    @Test void exactPrivateSubnet() throws Exception {
        InetAddress local = InetAddress.getByName("192.168.1.129");
        assertTrue(LanServer.sameNetwork(local, 25, InetAddress.getByName("192.168.1.140")));
        assertFalse(LanServer.sameNetwork(local, 25, InetAddress.getByName("192.168.1.12")));
        assertFalse(LanServer.sameNetwork(local, 0, local));
        assertFalse(LanServer.allowed(InetAddress.getByName("0.0.0.0")));
        assertFalse(LanServer.allowed(InetAddress.getByName("203.0.113.4")));
        assertFalse(LanServer.allowed(InetAddress.getByName("::")));
    }

    @Test void pairingHasExpiryFailureLimitPeerBindingAndRevocation() throws Exception {
        AtomicLong now = new AtomicLong();
        InetAddress peer = InetAddress.getByName("127.0.0.1");
        LanSessions store = new LanSessions(now::get);
        String code = store.issue();
        for (int i = 0; i < 5; i++) {
            assertNull(store.pair(peer, "wrong"));
        }
        assertNull(store.pair(peer, code));
        code = store.issue();
        now.addAndGet(TimeUnit.MINUTES.toNanos(5));
        assertNull(store.pair(peer, code));
        String session = store.pair(peer, store.issue());
        assertTrue(store.valid(peer, session));
        assertFalse(store.valid(InetAddress.getByName("127.0.0.2"), session));
        now.addAndGet(TimeUnit.HOURS.toNanos(8));
        assertFalse(store.valid(peer, session));
        for (int i = 0; i < 8; i++) {
            assertNotNull(store.pair(peer, store.issue()));
        }
        assertNull(store.pair(peer, store.issue()));
        store.revoke();
        assertEquals(0, store.size());
        assertNull(store.current());
    }

    private HttpClient client() throws Exception {
        KeyStore trust = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(temp.resolve("127.0.0.1.p12"))) {
            trust.load(in, Files.readString(temp.resolve("127.0.0.1.secret")).toCharArray());
        }
        TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tm.getTrustManagers(), null);
        return HttpClient.newBuilder().sslContext(context).version(HttpClient.Version.HTTP_1_1).build();
    }

    private static HttpResponse<String> send(HttpClient client, String url, String cookie, String origin, String body)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("X-Studio", "1");
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        if (body != null) {
            request.header("Origin", origin).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void tlsAndAuthorizationAcrossRestart() throws Exception {
        InetAddress local = InetAddress.getByName("127.0.0.1");
        LanIdentity id = LanIdentity.open(temp, local);
        HttpClient browser = client();
        AtomicInteger actions = new AtomicInteger();
        LanServer.Desktop desktop = new LanServer.Desktop() {
            public Object state(boolean edit) {
                assertTrue(SwingUtilities.isEventDispatchThread());
                return Map.of("edit", edit);
            }
            public void apply(Map<String,String> fields) {
                assertTrue(SwingUtilities.isEventDispatchThread());
                assertEquals("三维", fields.get("page"));
                actions.incrementAndGet();
            }
            public LanServer.Picture preview(String view) {
                throw new AssertionError("No unauthorized previews");
            }
        };
        String previous = null;
        for (boolean writable : new boolean[] { true, false }) {
            LanIdentity restored = LanIdentity.open(temp, local);
            assertEquals(id.fingerprint, restored.fingerprint);
            try (LanServer server = new LanServer(local, 8, 0, writable, restored, desktop)) {
                String url = server.origin;
                assertThrows(java.net.BindException.class, () ->
                        new LanServer(local, 8, URI.create(url).getPort(), false, restored, desktop));
                assertTrue(send(browser, url + "/", null, null, null).body().contains("连接工作台"));
                assertEquals(401, send(browser, url + "/api/state", previous, null, null).statusCode());
                assertEquals(401, send(browser, url + "/api/top", null, null, null).statusCode());
                String pair = "code=" + server.sessions.issue();
                var result = send(browser, url + "/api/pair", null, url, pair);
                assertEquals(200, result.statusCode());
                String header = result.headers().firstValue("set-cookie").orElseThrow();
                assertTrue(header.contains("Secure") && header.contains("HttpOnly") && header.contains("SameSite=Strict"));
                String cookie = header.split(";")[0];
                assertEquals(401, send(browser, url + "/api/pair", null, url, pair).statusCode());
                String command = "command=page&page=%E4%B8%89%E7%BB%B4";
                String action = url + "/api/action";
                assertEquals(403, send(browser, action, cookie, "https://other.invalid", command).statusCode());
                assertEquals(401, send(browser, action, null, url, command).statusCode());
                assertEquals(404, send(browser, url + "/api/motion", cookie, url, command).statusCode());
                assertEquals(writable ? 200 : 403, send(browser, action, cookie, url, command).statusCode());
                assertEquals(1, actions.get());
                if (writable) {
                    assertEquals(400, send(browser, action, cookie, url, "x=" + "a".repeat(4096)).statusCode());
                    assertEquals(400, send(browser, action, cookie, url, "x=1&x=2").statusCode());
                }
                previous = cookie;
                if (!writable) {
                    assertEquals(200, send(browser, url + "/api/logout", cookie, url, "logout=1").statusCode());
                    assertEquals(401, send(browser, url + "/api/state", cookie, null, null).statusCode());
                }
            }
        }
    }
}
