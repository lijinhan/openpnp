// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.lan;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLParameters;
import javax.swing.SwingUtilities;

/** No file server, reflection-based actions, robot input, camera capture or raw machine API. */
public final class LanServer implements AutoCloseable {
    public interface Desktop {
        // Executed on the event thread. Only immutable snapshots may leave this boundary.
        Object state(boolean edit);
        void apply(Map<String, String> fields);
        Picture preview(String view);
    }

    public interface Picture {
        byte[] render() throws IOException;
    }

    public static final class Conflict extends RuntimeException {
        public Conflict(String message) {
            super(message);
        }
    }

    private static final String COOKIE = "__Host-studio=";
    private static final String FLAGS = "; Path=/; Secure; HttpOnly; SameSite=Strict";
    private static final Gson JSON = new Gson();
    private final HttpsServer listener;
    private final Desktop desktop;
    private final InetAddress local;
    private final int prefix;
    private final boolean edit;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(20), task -> {
                Thread thread = new Thread(task, "Studio LAN");
                thread.setDaemon(true);
                return thread;
            });
    final LanSessions sessions = new LanSessions(System::nanoTime);
    final String origin;
    final String fingerprint;
    private volatile boolean open = true;

    static boolean allowed(InetAddress ip) {
        return ip instanceof Inet4Address && (ip.isLoopbackAddress() || ip.isSiteLocalAddress());
    }

    static boolean sameNetwork(InetAddress local, int prefix, InetAddress other) {
        if (!allowed(local) || !allowed(other) || prefix <= 0 || prefix > 32) {
            return false;
        }
        byte[] a = local.getAddress(), b = other.getAddress();
        for (int i = 0; i < prefix; i++) {
            if (((a[i / 8] ^ b[i / 8]) & (128 >> (i % 8))) != 0) {
                return false;
            }
        }
        return true;
    }

    LanServer(InetAddress address, int prefix, int port, boolean edit, LanIdentity identity, Desktop desktop)
            throws IOException {
        if (!allowed(address) || !sameNetwork(address, prefix, address)) {
            throw new IllegalArgumentException("请选择本机私有 IPv4 地址。");
        }
        this.local = address;
        this.prefix = prefix;
        this.desktop = desktop;
        this.edit = edit;
        fingerprint = identity.fingerprint;
        listener = HttpsServer.create(new InetSocketAddress(local, port), 16);
        listener.setHttpsConfigurator(new HttpsConfigurator(identity.context) {
            @Override public void configure(HttpsParameters params) {
                SSLParameters tls = getSSLContext().getDefaultSSLParameters();
                tls.setProtocols(new String[] { "TLSv1.3", "TLSv1.2" });
                params.setSSLParameters(tls);
            }
        });
        origin = "https://" + local.getHostAddress() + ":" + listener.getAddress().getPort();
        workers.allowCoreThreadTimeOut(true);
        listener.setExecutor(workers);
        listener.createContext("/", this::handle);
        listener.start();
    }

    @Override public void close() {
        open = false;
        sessions.revoke();
        listener.stop(0);
        workers.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            route(exchange);
        }
        catch (IllegalArgumentException bad) {
            error(exchange, 400, "请求参数无效，请检查输入。");
        }
        catch (Exception unavailable) {
            if (exchange.getResponseCode() < 0) {
                error(exchange, 503, "工作台暂时不可用，请刷新后核对。");
            }
        }
        finally {
            exchange.close();
        }
    }

    private void route(HttpExchange x) throws Exception {
        String path = x.getRequestURI().getRawPath();
        InetAddress peer = x.getRemoteAddress().getAddress();
        var h = x.getRequestHeaders();
        if (!open || !sameNetwork(local, prefix, peer) || !origin.equals("https://" + h.getFirst("Host"))
                || x.getRequestURI().getRawQuery() != null || x.getRequestURI().isAbsolute()) {
            error(x, 403, "请使用桌面显示的本机地址。");
            return;
        }
        boolean get = "GET".equals(x.getRequestMethod());
        if (get && ("/".equals(path) || "/studio.css".equals(path) || "/studio.js".equals(path))) {
            String name = "/".equals(path) ? "/index.html" : path;
            try (InputStream stream = LanServer.class.getResourceAsStream(name.substring(1))) {
                String mime = name.endsWith(".js") ? "text/javascript" : name.endsWith(".css") ? "text/css" : "text/html";
                respond(x, 200, mime + "; charset=utf-8", stream.readAllBytes());
            }
            return;
        }
        if (!"1".equals(h.getFirst("X-Studio")) || (!get && (!"POST".equals(x.getRequestMethod())
                || !origin.equals(h.getFirst("Origin"))
                || !"application/x-www-form-urlencoded".equals(h.getFirst("Content-Type"))))) {
            error(x, 403, "请从工作台网页执行此操作。");
            return;
        }
        if (!get && "/api/pair".equals(path)) {
            String token = sessions.pair(peer, form(x).getOrDefault("code", ""));
            if (token == null) {
                error(x, 401, "配对码无效、已过期或已达 8 台上限。请在桌面重新获取。");
                return;
            }
            x.getResponseHeaders().set("Set-Cookie", COOKIE + token + FLAGS);
            json(x, 200, Map.of("ok", true));
            return;
        }
        String value = "";
        for (String line : h.getOrDefault("Cookie", java.util.List.of())) {
            for (String entry : line.split(";")) {
                if (entry.strip().startsWith(COOKIE)) {
                    value = entry.strip().substring(COOKIE.length());
                }
            }
        }
        final String token = value;
        if (!sessions.valid(peer, token)) {
            error(x, 401, "请在工作台上获取一次性配对码。");
            return;
        }
        if (!get && "/api/logout".equals(path)) {
            sessions.logout(token);
            x.getResponseHeaders().set("Set-Cookie", COOKIE + FLAGS + "; Max-Age=0");
            json(x, 200, Map.of("ok", true));
            return;
        }
        boolean action = !get && "/api/action".equals(path);
        boolean preview = get && ("/api/top".equals(path) || "/api/angle".equals(path));
        if (!action && !preview && !(get && "/api/state".equals(path))) {
            error(x, 404, "未知操作");
            return;
        }
        if (action && !edit) {
            error(x, 403, "本机仅允许查看。");
            return;
        }
        Map<String, String> fields = action ? form(x) : Map.of();
        FutureTask<Object> fetch = new FutureTask<>(() -> {
            if (!open || !sessions.valid(peer, token)) {
                throw new Conflict("授权已失效。");
            }
            if (action) {
                desktop.apply(fields);
            }
            return preview ? desktop.preview(path.substring(5)) : desktop.state(edit);
        });
        SwingUtilities.invokeLater(fetch);
        try {
            Object result = fetch.get(2, TimeUnit.SECONDS);
            if (preview) {
                respond(x, 200, "image/png", ((Picture)result).render());
            }
            else {
                json(x, 200, result);
            }
        }
        catch (java.util.concurrent.ExecutionException ex) {
            if (ex.getCause() instanceof Conflict) {
                error(x, 409, ex.getCause().getMessage());
            }
            else if (ex.getCause() instanceof IllegalArgumentException) {
                error(x, 400, "请检查名称、坐标、尺寸和角度。");
            }
            else {
                throw ex;
            }
        }
        finally {
            fetch.cancel(false);
        }
    }

    private static Map<String, String> form(HttpExchange exchange) throws IOException {
        int length = Integer.parseInt(exchange.getRequestHeaders().getFirst("Content-Length"));
        if (length < 1 || length > 4096 || exchange.getRequestHeaders().containsKey("Transfer-Encoding")) {
            throw new IllegalArgumentException();
        }
        byte[] input = exchange.getRequestBody().readNBytes(length);
        if (input.length != length) {
            throw new IllegalArgumentException();
        }
        Map<String, String> values = new HashMap<>();
        for (String field : new String(input, StandardCharsets.UTF_8).split("&")) {
            String[] pair = field.split("=", 2);
            if (pair.length != 2 || !pair[0].matches("[a-z]+")
                    || values.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8)) != null) {
                throw new IllegalArgumentException();
            }
        }
        return values;
    }

    private static void error(HttpExchange exchange, int status, String message) throws IOException {
        json(exchange, status, Map.of("error", message));
    }

    private static void json(HttpExchange exchange, int status, Object value) throws IOException {
        respond(exchange, status, "application/json; charset=utf-8", JSON.toJson(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void respond(HttpExchange x, int status, String type, byte[] data) throws IOException {
        var headers = x.getResponseHeaders();
        headers.set("Content-Type", type);
        headers.set("Cache-Control", "no-store");
        headers.set("Content-Security-Policy", "default-src 'self'; img-src 'self' blob:; frame-ancestors 'none'; "
                + "object-src 'none'; base-uri 'none'; form-action 'self'");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        x.sendResponseHeaders(status, data.length);
        x.getResponseBody().write(data);
    }
}
