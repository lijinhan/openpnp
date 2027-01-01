// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.lan;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/** Private to the Studio profile. Never import this certificate into the system trust store. */
final class LanIdentity {
    final SSLContext context;
    final String fingerprint;

    private LanIdentity(KeyStore keys, char[] password) throws Exception {
        X509Certificate certificate = (X509Certificate) keys.getCertificate("studio");
        certificate.checkValidity();
        StringJoiner hex = new StringJoiner(":");
        for (byte b : MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded())) {
            hex.add(String.format(Locale.ROOT, "%02X", b));
        }
        fingerprint = hex.toString();
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys, password);
        context = SSLContext.getInstance("TLS");
        context.init(km.getKeyManagers(), null, null);
    }

    static LanIdentity open(Path folder, InetAddress ip) throws Exception {
        String host = ip.getHostAddress();
        Files.createDirectories(folder);
        Path store = folder.resolve(host + ".p12");
        Path secret = folder.resolve(host + ".secret");
        if (!Files.exists(secret)) {
            if (Files.exists(store)) {
                throw new IOException("证书口令文件缺失");
            }
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            Files.writeString(secret, Base64.getEncoder().encodeToString(random),
                    java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        String password = Files.readString(secret);
        if (Files.isRegularFile(store)) {
            KeyStore keys = read(store, password);
            X509Certificate certificate = (X509Certificate) keys.getCertificate("studio");
            if (certificate.getNotAfter().after(new Date(System.currentTimeMillis() + 86400000L))) {
                return new LanIdentity(keys, password.toCharArray());
            }
        }
        String name = java.io.File.separatorChar == '\\' ? "keytool.exe" : "keytool";
        Path tool = Path.of(System.getProperty("java.home"), "bin", name);
        Path temp = Files.createTempDirectory(folder, "key-");
        Path output = temp.resolve("new.p12");
        try {
            ProcessBuilder builder = new ProcessBuilder(tool.toString(), "-genkeypair", "-noprompt",
                    "-alias", "studio", "-storetype", "PKCS12", "-keystore", output.toString(),
                    "-storepass:env", "STUDIO_TLS_SECRET", "-keyalg", "EC", "-keysize", "256",
                    "-dname", "CN=" + host, "-ext", "SAN=ip:" + host, "-ext", "EKU=serverAuth",
                    "-validity", "365");
            builder.environment().put("STUDIO_TLS_SECRET", password);
            builder.environment().remove("JAVA_TOOL_OPTIONS");
            builder.environment().remove("_JAVA_OPTIONS");
            builder.environment().remove("JDK_JAVA_OPTIONS");
            Process child = builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (!child.waitFor(25, TimeUnit.SECONDS) || child.exitValue() != 0) {
                    throw new IOException("无法生成本机证书");
                }
            }
            finally {
                child.destroyForcibly();
            }
            LanIdentity result = new LanIdentity(read(output, password), password.toCharArray());
            Files.move(output, store, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return result;
        }
        finally {
            Files.deleteIfExists(output);
            Files.deleteIfExists(temp);
        }
    }

    private static KeyStore read(Path file, String password) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(file)) {
            keys.load(in, password.toCharArray());
        }
        return keys;
    }
}
