// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.production;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One local record per material. No relation to OpenPnP Part or Feeder persistence. */
public final class StockBook {
    private static final String VERSION = "Studio-stock-v1";
    private static final Pattern LABEL = Pattern.compile("(?i)(?<![a-z0-9])C[1-9][0-9]{1,10}(?![a-z0-9])");
    private final Path file;
    private byte[] snapshot;
    private Map<String,Item> records = Map.of();

    public static String scan(String label) {
        Matcher m = LABEL.matcher(label);
        String found = null;
        while (m.find()) {
            String id = m.group().toUpperCase(Locale.ROOT);
            if (found != null && !found.equals(id)) {
                throw new IllegalArgumentException("标签包含多个立创编号，请手动输入。");
            }
            found = id;
        }
        if (found == null) {
            throw new IllegalArgumentException("未找到独立的立创编号，请手动输入。");
        }
        return found;
    }

    static String text(String value) {
        if (value == null || value.length() > 128 || value.chars().anyMatch(Character::isISOControl)
                || value.contains("<") || value.contains(">")) {
            throw new IllegalArgumentException("请使用 128 字以内的单行纯文本，不含尖括号。");
        }
        return value.strip();
    }

    public static final class Item {
        public final String id, value, footprint, location;
        public final int count, minimum;

        public Item(String id, String value, String footprint, String location, int count, int minimum) {
            this.id = text(id).toUpperCase(Locale.ROOT);
            this.value = text(value);
            this.footprint = text(footprint);
            this.location = text(location);
            this.count = count;
            this.minimum = minimum;
            if (!this.id.matches("[A-Z0-9][A-Z0-9_.-]{0,47}") || this.value.isBlank() || this.footprint.isBlank()
                    || count < 0 || minimum < 0 || count > 100000000 || minimum > 100000000) {
                throw new IllegalArgumentException("请填写编号、规格和封装。编号用英文或数字开头，数量为 0 至 1 亿的整数。");
            }
        }

        public boolean low() {
            return count <= minimum;
        }
    }

    public StockBook(Path directory) throws IOException {
        file = directory.resolve("studio-stock-v1.tsv");
        snapshot = current();
        if (snapshot != null) {
            Map<String,Item> result = new LinkedHashMap<>();
            try {
                String[] lines = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(snapshot))
                        .toString().split("\n", -1);
                if (!VERSION.equals(lines[0]) || lines.length < 2 || !lines[lines.length-1].isEmpty()) {
                    throw new IllegalArgumentException();
                }
                for (int i = 1; i < lines.length-1; i++) {
                    String[] f = lines[i].split("\t", -1);
                    if (f.length != 6) {
                        throw new IllegalArgumentException();
                    }
                    Item entry = new Item(f[0], f[1], f[2], f[3], Integer.parseInt(f[4]), Integer.parseInt(f[5]));
                    if (result.put(entry.id, entry) != null) {
                        throw new IllegalArgumentException();
                    }
                }
            }
            catch (IllegalArgumentException | java.nio.charset.CharacterCodingException damaged) {
                throw new IOException("物料库格式损坏，已保留原文件。请检查 studio-stock-v1.tsv。", damaged);
            }
            records = Collections.unmodifiableMap(result);
        }
    }

    private byte[] current() throws IOException {
        return Files.notExists(file) ? null : Sheet.read(file);
    }

    public Map<String,Item> items() {
        return records;
    }

    public void verify() throws IOException {
        if (!Arrays.equals(snapshot, current())) {
            throw new IOException("物料库已在其他窗口更改，请在物料库中点击「重新读取」后核对。");
        }
    }

    public void reload() throws IOException {
        StockBook updated = new StockBook(file.getParent());
        records = updated.records;
        snapshot = updated.snapshot;
    }

    public void change(String oldId, Item item) throws IOException {
        Map<String,Item> next = new LinkedHashMap<>(records);
        if (oldId != null && next.remove(oldId) == null) {
            throw new IllegalArgumentException("请重新选择物料。");
        }
        if (item != null && next.put(item.id,item) != null) {
            throw new IllegalArgumentException("物料编号已存在，请编辑已有记录。");
        }
        StringBuilder body = new StringBuilder(VERSION + "\n");
        for (Item v : next.values()) {
            body.append(String.join("\t",v.id,v.value,v.footprint,v.location,
                    Integer.toString(v.count),Integer.toString(v.minimum))).append('\n');
        }
        byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
        if (data.length > Sheet.LIMIT) {
            throw new IOException("本地物料库超过 4 MB。");
        }
        try (var channel = java.nio.channels.FileChannel.open(file.resolveSibling("studio-stock-v1.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            if (lock == null) {
                throw new IOException("物料库正在写入，请稍后重试。");
            }
            verify();
            Path temp = Files.createTempFile(file.getParent(),"stock-", ".tmp");
            try {
                Files.write(temp,data);
                Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }
            finally {
                Files.deleteIfExists(temp);
            }
        }
        snapshot = data;
        records = Collections.unmodifiableMap(next);
    }
}
