// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.lan;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.openpnp.gui.MainFrame;
import org.openpnp.gui.twin.LanDesktop;
import org.openpnp.gui.twin.StudioBridge;
import org.openpnp.model.Configuration;

/** Only instantiated by Studio. Network and keystore setup run outside Swing. */
public final class LanControl {
    private final MainFrame frame;
    private final JMenuItem menu;
    private final Path directory;
    private final Path settings;
    private final LanDesktop desktop;
    private final JComboBox<String> addresses = new JComboBox<>();
    private final JTextField port = new JTextField("8443");
    private final JCheckBox edit = new JCheckBox("允许切换桌面页面、调整视角和编辑虚拟布局");
    private final JLabel status = new JLabel("未启用");
    private final JTextField url = new JTextField();
    private final JTextArea fingerprint = new JTextArea(3, 36);
    private final JLabel code = new JLabel("尚未生成");
    private final JLabel sessions = new JLabel();
    private final JButton start = new JButton("启用并记住");
    private final JButton stop = new JButton("关闭访问");
    private final JButton pair = new JButton("生成配对码");
    private final JButton revoke = new JButton("断开全部");
    private LanServer server;
    private JDialog window;
    private boolean pending;
    private boolean closed;

    public LanControl(MainFrame frame, JMenuItem menu, StudioBridge bridge, Configuration config) {
        this.frame = frame;
        this.menu = menu;
        directory = config.getConfigurationDirectory().toPath().resolve("studio-lan");
        settings = directory.resolve("settings.properties");
        desktop = new LanDesktop(frame, bridge, config.getMachine());
        menu.addActionListener(event -> show());
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                closed = true;
                disconnect();
            }
        });
        if (Files.isRegularFile(settings)) {
            // Resolve saved preferences before the menu can enumerate or select another NIC.
            try (var reader = Files.newBufferedReader(settings)) {
                Properties values = new Properties();
                values.load(reader);
                String ip = values.getProperty("ip");
                if (ip == null || ip.isBlank()) {
                    throw new IOException("缺少监听地址");
                }
                addresses.addItem(ip);
                port.setText(values.getProperty("port"));
                edit.setSelected(Boolean.parseBoolean(values.getProperty("edit")));
                if ("true".equals(values.getProperty("enabled"))) {
                    start(false);
                }
            }
            catch (Exception error) {
                fail("无法读取网络设置，请重新配置。");
            }
        }
    }

    static Map<String, InterfaceAddress> interfaces() throws IOException {
        Map<String, InterfaceAddress> result = new LinkedHashMap<>();
        for (NetworkInterface nic : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (nic.isUp()) {
                for (InterfaceAddress a : nic.getInterfaceAddresses()) {
                    InetAddress ip = a.getAddress();
                    if (LanServer.allowed(ip) && a.getNetworkPrefixLength() > 0) {
                        result.put(ip.getHostAddress(), a);
                    }
                }
            }
        }
        return result;
    }

    private void show() {
        if (window == null) {
            build();
        }
        if (!pending && server == null) {
            try {
                Object selected = addresses.getSelectedItem();
                var available = interfaces();
                addresses.removeAllItems();
                available.keySet().forEach(addresses::addItem);
                if (available.containsKey(selected)) {
                    addresses.setSelectedItem(selected);
                }
                else {
                    if (selected != null && available.containsKey("127.0.0.1")) {
                        addresses.setSelectedItem("127.0.0.1");
                    }
                    else {
                        available.keySet().stream().filter(a -> !a.startsWith("127.")).findFirst()
                                .ifPresent(addresses::setSelectedItem);
                    }
                }
            }
            catch (IOException ex) {
                fail("无法读取网卡，请检查连接。");
            }
        }
        update();
        window.pack();
        window.setLocationRelativeTo(frame);
        window.setVisible(true);
        window.toFront();
    }

    private void build() {
        window = new JDialog(frame, "局域网访问 · Studio", false);
        JPanel card = new JPanel(new BorderLayout(10, 12));
        card.setBorder(new EmptyBorder(18, 20, 16, 20));
        JPanel top = new JPanel(new GridLayout(0, 1, 0, 6));
        top.add(new JLabel("网页工作台    /    仅限可信局域网", SwingConstants.LEFT));
        top.add(new JLabel("启用后随工作台启动。仅允许同一子网，127.0.0.1 仅限本机。"));
        JPanel row = new JPanel(new GridLayout(1, 4, 8, 0));
        row.add(new JLabel("本机 IPv4"));
        row.add(addresses);
        row.add(new JLabel("端口（1024–65535）"));
        row.add(port);
        top.add(row);
        top.add(edit);
        top.add(new JLabel("未勾选时仅查看。网页不能控制运动。更改设置前请先关闭访问。"));
        JPanel controls = new JPanel(new GridLayout(1, 2, 8, 0));
        controls.add(start);
        controls.add(stop);
        top.add(controls);
        top.add(status);
        url.setEditable(false);
        top.add(url);
        top.add(new JLabel("首次连接先核对浏览器中的 SHA-256 证书指纹，不一致请断开。"));
        card.add(top, BorderLayout.NORTH);
        fingerprint.setEditable(false);
        fingerprint.setLineWrap(true);
        card.add(fingerprint, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new GridLayout(0, 1, 0, 6));
        JPanel pairing = new JPanel(new GridLayout(1, 4, 8, 0));
        pairing.add(pair);
        pairing.add(code);
        pairing.add(sessions);
        pairing.add(revoke);
        bottom.add(pairing);
        bottom.add(new JLabel("配对码 5 分钟内可用一次。会话最长 8 小时，关闭服务或重启后重新配对。"));
        card.add(bottom, BorderLayout.SOUTH);
        window.setContentPane(card);
        start.addActionListener(e -> start(true));
        stop.addActionListener(e -> {
            disconnect();
            try {
                write(null, 0, false);
                status.setText("已关闭，下次启动不再监听。");
                menu.setText("局域网访问…");
            }
            catch (IOException error) {
                fail("本次已关闭，无法保存停用设置，请检查目录权限。");
            }
            update();
        });
        pair.addActionListener(e -> {
            if (server != null) {
                server.sessions.issue();
                update();
            }
        });
        revoke.addActionListener(e -> {
            if (server != null) {
                server.sessions.revoke();
                update();
            }
        });
        Timer timer = new Timer(1000, event -> update());
        window.addHierarchyListener(event -> {
            if (window.isShowing()) {
                timer.start();
            }
            else {
                timer.stop();
            }
        });
    }

    private void update() {
        boolean active = server != null;
        addresses.setEnabled(!active && !pending);
        port.setEnabled(!active && !pending);
        edit.setEnabled(!active && !pending);
        start.setEnabled(!active && !pending);
        stop.setEnabled(!pending && (active || Files.exists(settings)));
        pair.setEnabled(active);
        revoke.setEnabled(active);
        String current = active ? server.sessions.current() : null;
        code.setText(current == null ? "无有效配对码" : current);
        sessions.setText(active ? "已配对 " + server.sessions.size() + " / 8" : "未连接");
    }

    private void start(boolean remember) {
        if (closed || pending || server != null) {
            return;
        }
        int number;
        try {
            number = Integer.parseInt(port.getText().strip());
            if (number < 1024 || number > 65535) {
                throw new NumberFormatException();
            }
        }
        catch (NumberFormatException error) {
            fail("请输入 1024 至 65535 之间的端口。");
            return;
        }
        String ip = (String) addresses.getSelectedItem();
        boolean writable = edit.isSelected();
        pending = true;
        status.setText("正在检查网卡、证书和端口…");
        update();
        new SwingWorker<LanServer, Void>() {
            @Override protected LanServer doInBackground() throws Exception {
                InterfaceAddress nic = interfaces().get(ip);
                if (nic == null) {
                    throw new java.net.NoRouteToHostException();
                }
                LanIdentity identity = LanIdentity.open(directory, nic.getAddress());
                return new LanServer(nic.getAddress(), nic.getNetworkPrefixLength(), number, writable, identity, desktop);
            }

            @Override protected void done() {
                pending = false;
                try {
                    server = get();
                    if (closed) {
                        disconnect();
                        return;
                    }
                    if (remember) {
                        write(ip, number, writable);
                    }
                    menu.setText("局域网访问 · " + number + "…");
                    status.setText(writable ? "运行中 · 允许操作工作台" : "运行中 · 仅查看");
                    url.setText(server.origin);
                    fingerprint.setText(server.fingerprint);
                }
                catch (Exception error) {
                    disconnect();
                    Throwable cause = error.getCause();
                    fail(cause instanceof java.net.BindException ? "地址或端口已占用，请更换端口。"
                            : cause instanceof java.net.NoRouteToHostException ? "原网卡地址不可用，请重新选择。"
                            : "启用失败，请检查目录权限、证书和 Java keytool。");
                }
                update();
            }
        }.execute();
    }

    private void disconnect() {
        if (server != null) {
            server.close();
            server = null;
        }
        url.setText("");
        fingerprint.setText("");
    }

    private void fail(String message) {
        status.setText(message);
        menu.setText("局域网访问 · 待检查…");
    }

    private void write(String ip, int number, boolean writable) throws IOException {
        if (ip == null) {
            Files.deleteIfExists(settings);
            return;
        }
        Properties values = new Properties();
        values.setProperty("ip", ip);
        values.setProperty("port", Integer.toString(number));
        values.setProperty("enabled", "true");
        values.setProperty("edit", Boolean.toString(writable));
        Path temp = Files.createTempFile(directory, "settings", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp)) {
                values.store(writer, "Studio LAN settings");
            }
            Files.move(temp, settings, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        finally {
            Files.deleteIfExists(temp);
        }
    }
}
