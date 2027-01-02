// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.production;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Limited, strict delimited input. Never evaluate spreadsheet formulas. */
final class Sheet {
    private final Map<String,Integer> columns = new HashMap<>();
    final List<List<String>> rows = new ArrayList<>();
    static final int LIMIT = 4 * 1024 * 1024;

    static byte[] read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("请选择普通文件。");
        }
        try (var stream = Files.newInputStream(file)) {
            byte[] data = stream.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) {
                throw new IOException("文件超过 4 MB，请按单板拆分。");
            }
            return data;
        }
    }

    static Sheet decode(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes);
        try {
            return new Sheet(StandardCharsets.UTF_8.newDecoder().decode(data).toString());
        }
        catch (CharacterCodingException badEncoding) {
            data.rewind();
            return new Sheet(Charset.forName("GB18030").newDecoder().decode(data).toString());
        }
    }

    Sheet(String source) {
        String text = source.startsWith("\ufeff") ? source.substring(1) : source;
        String first = text.lines().findFirst().orElse("");
        char separator = first.contains("\t") ? '\t' : first.contains(";") && !first.contains(",") ? ';' : ',';
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean closed = false;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : '\n';
            if (quoted) {
                if (c != '"') {
                    field.append(c);
                }
                else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                }
                else {
                    quoted = false;
                    closed = true;
                }
            }
            else if (c == separator || c == '\n' || c == '\r') {
                row.add(field.toString().strip());
                field.setLength(0);
                closed = false;
                if (row.size() > 128) {
                    throw new IllegalArgumentException("超过 128 列或 20000 行。");
                }
                if (c != separator) {
                    if (row.size() > 1 || !row.get(0).isEmpty()) {
                        if (rows.size() == 20001) {
                            throw new IllegalArgumentException("超过 20000 行。");
                        }
                        rows.add(row);
                    }
                    row = new ArrayList<>();
                }
            }
            else if (c == '"' && field.length() == 0 && !closed) {
                quoted = true;
            }
            else if (closed || c == '"' || c == 0) {
                throw new IllegalArgumentException("第 " + (rows.size()+1) + " 条记录格式错误，请检查引号及分隔符。");
            }
            else {
                field.append(c);
            }
            if (field.length() > 8192) {
                throw new IllegalArgumentException("单元格过长。");
            }
        }
        if (quoted || rows.size() < 2) {
            throw new IllegalArgumentException("请检查引号和内容，文件需要表头和数据行。");
        }
        List<String> header = rows.remove(0);
        for (int i = 0; i < header.size(); i++) {
            String key = key(header.get(i));
            if (!key.isEmpty() && columns.put(key, i) != null) {
                throw new IllegalArgumentException("表头重复 · " + key);
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).size() != header.size()) {
                throw new IllegalArgumentException("第 " + (i+2) + " 行列数与表头不一致。多位号请加双引号。");
            }
        }
    }

    private static String key(String value) {
        return value.replaceAll("[ _-]", "").toLowerCase(Locale.ROOT);
    }

    int find(String... aliases) {
        for (String alias : aliases) {
            Integer index = columns.get(key(alias));
            if (index != null) {
                return index;
            }
        }
        return -1;
    }

    int require(String... aliases) {
        int index = find(aliases);
        if (index < 0) {
            throw new IllegalArgumentException("缺少列 · " + aliases[0] + "。请选择带表头的 CSV。");
        }
        return index;
    }

    static String at(List<String> row, int column) {
        return column < 0 ? "" : row.get(column);
    }

    static void line(StringBuilder out, String... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            String value = fields[i];
            if (value.matches("(?s)^[=+@-].*") && !value.matches("-?[0-9]+(?:\\.[0-9]+)?")) {
                value = "'" + value;
            }
            out.append('"').append(value.replace("\"","\"\"")).append('"');
        }
        out.append("\r\n");
    }
}
