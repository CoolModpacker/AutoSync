/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small TOML reader for Forge/NeoForge mods.toml. It supports the subset used
 * by mod metadata: tables, arrays of tables, strings, booleans, numbers and
 * single-line arrays. It never executes anything.
 */
final class TomlLite {

    private TomlLite() {
    }

    static List<Block> parse(String text) {
        List<Block> blocks = new ArrayList<>();
        Block current = new Block("");
        blocks.add(current);
        if (text == null) {
            return blocks;
        }
        String[] lines = text.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String line = stripComment(lines[i]).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[[") && line.endsWith("]]")) {
                String section = line.substring(2, line.length() - 2).trim();
                current = new Block(section);
                blocks.add(current);
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                String section = line.substring(1, line.length() - 1).trim();
                current = new Block(section);
                blocks.add(current);
                continue;
            }
            int equals = findEquals(line);
            if (equals <= 0) {
                continue;
            }
            String key = line.substring(0, equals).trim();
            String value = line.substring(equals + 1).trim();
            while (value.startsWith("[") && !balanced(value) && i + 1 < lines.length) {
                value += " " + stripComment(lines[++i]).trim();
            }
            current.values.put(key, value);
        }
        return blocks;
    }

    static String str(Map<String, String> values, String key, String fallback) {
        String value = values.get(key);
        if (value == null) {
            return fallback;
        }
        value = value.trim();
        if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
            || (value.startsWith("'") && value.endsWith("'")))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    static boolean bool(Map<String, String> values, String key, boolean fallback) {
        String value = values.get(key);
        if (value == null) {
            return fallback;
        }
        return "true".equalsIgnoreCase(value.trim());
    }

    static List<String> array(Map<String, String> values, String key) {
        List<String> result = new ArrayList<>();
        String value = values.get(key);
        if (value == null) {
            return result;
        }
        value = value.trim();
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        for (String part : value.split(",")) {
            String item = part.trim();
            if (item.length() >= 2 && ((item.startsWith("\"") && item.endsWith("\""))
                || (item.startsWith("'") && item.endsWith("'")))) {
                item = item.substring(1, item.length() - 1);
            }
            if (!item.isEmpty()) {
                result.add(item);
            }
        }
        return result;
    }

    private static int findEquals(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' || c == '\'') {
                quoted = !quoted;
            } else if (c == '=' && !quoted) {
                return i;
            }
        }
        return -1;
    }

    private static boolean balanced(String value) {
        int square = 0;
        int curly = 0;
        boolean quoted = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\'') {
                quoted = !quoted;
            } else if (!quoted) {
                if (c == '[') {
                    square++;
                } else if (c == ']') {
                    square--;
                } else if (c == '{') {
                    curly++;
                } else if (c == '}') {
                    curly--;
                }
            }
        }
        return square <= 0 && curly <= 0;
    }

    private static String stripComment(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' || c == '\'') {
                quoted = !quoted;
            } else if (c == '#' && !quoted) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    static final class Block {
        final String section;
        final Map<String, String> values = new LinkedHashMap<>();

        Block(String section) {
            this.section = section;
        }
    }
}
