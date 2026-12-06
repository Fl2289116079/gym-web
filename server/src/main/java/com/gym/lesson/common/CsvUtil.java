package com.gym.lesson.common;

import java.util.List;

/**
 * CSV 导出工具（继承单机版语义：UTF-8 BOM，Excel 直接打开不乱码）。
 */
public final class CsvUtil {

    private CsvUtil() {
    }

    /**
     * 生成带 BOM 的 CSV 字节。
     *
     * @param headers 中文表头
     * @param rows    数据行（全部转字符串）
     */
    public static byte[] toCsvBytes(List<String> headers, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF'); // UTF-8 BOM
        appendLine(sb, headers);
        for (List<String> row : rows) {
            appendLine(sb, row);
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void appendLine(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(escape(cells.get(i)));
        }
        sb.append("\r\n");
    }

    /** RFC 4180 转义：含逗号/引号/换行的字段加引号，内部引号翻倍 */
    private static String escape(String v) {
        if (v == null) return "";
        String s = v.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ');
        if (s.contains(",") || s.contains("\"")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
