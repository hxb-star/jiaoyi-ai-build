package com.jiaoyi.supervision;

import java.util.List;

/** 安全 CSV 输出：UTF-8 BOM、CRLF 行尾、引号转义与 Excel 公式前缀中和。 */
public final class CsvWriter {

    private CsvWriter() {
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        String safe = value;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || first == '\t' || first == '\r' || first == '\n') {
                safe = "'" + safe;
            }
        }
        if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0
                || safe.indexOf('\r') >= 0 || safe.indexOf('\n') >= 0) {
            safe = "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    public static String row(List<?> cells) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                line.append(',');
            }
            Object cell = cells.get(i);
            line.append(escape(cell == null ? null : String.valueOf(cell)));
        }
        return line.toString();
    }

    public static String document(List<String> header, List<? extends List<?>> rows) {
        StringBuilder out = new StringBuilder("\uFEFF");
        out.append(row(header)).append("\r\n");
        for (List<?> cells : rows) {
            out.append(row(cells)).append("\r\n");
        }
        return out.toString();
    }
}
