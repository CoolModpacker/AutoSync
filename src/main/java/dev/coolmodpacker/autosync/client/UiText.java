package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public final class UiText {

    private UiText() {
    }

    public static Component literal(String text) {
        //? if >=1.19 {
        return Component.literal(text);
        //?} else {
        /*return new net.minecraft.network.chat.TextComponent(text);
        *///?}
    }

    public static Component empty() {
        //? if >=1.19 {
        return Component.empty();
        //?} else {
        /*return new net.minecraft.network.chat.TextComponent("");
        *///?}
    }

    public static List<String> wrap(String text, int maxChars) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return lines;
        }
        String[] words = text.split("\\s+");
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            if (line.length() > 0 && line.length() + 1 + word.length() > maxChars) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (word.length() > maxChars) {
                if (line.length() > 0) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                int start = 0;
                while (start < word.length()) {
                    int end = Math.min(maxChars, word.length() - start);
                    lines.add(word.substring(start, start + end));
                    start += end;
                }
                continue;
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }

    public static String shortText(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, Math.max(0, maxChars - 1)) + "…";
    }

    /**
     * Pixel-aware text fitting for buttons and labels. Unlike shortText this
     * measures the real font width, so translated or wide glyphs never clip
     * outside narrow windows.
     */
    public static String fit(Font font, String text, int maxPx) {
        if (text == null) {
            return "";
        }
        if (font == null || maxPx <= 0 || font.width(text) <= maxPx) {
            return text;
        }
        String ellipsis = "…";
        int ellipsisWidth = font.width(ellipsis);
        if (ellipsisWidth > maxPx) {
            return "";
        }
        int limit = maxPx - ellipsisWidth;
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) / 2;
            if (font.width(text.substring(0, mid)) <= limit) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        if (low > 0 && Character.isHighSurrogate(text.charAt(low - 1))) {
            low--;
        }
        return text.substring(0, low) + ellipsis;
    }

    /**
     * Word wrap measured in pixels instead of characters. Long words are
     * split at a character boundary so no line exceeds maxPx.
     */
    public static List<String> wrap(Font font, String text, int maxPx) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.trim().isEmpty() || maxPx <= 0) {
            return lines;
        }
        if (font == null) {
            return wrap(text, Math.max(1, maxPx / 6));
        }
        String normalized = text.trim().replace('\r', ' ');
        String[] paragraphs = normalized.split("\n", -1);
        for (String paragraph : paragraphs) {
            if (paragraph.trim().isEmpty()) {
                continue;
            }
            String[] words = paragraph.trim().split("\\s+");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String candidate = line.length() == 0 ? word : line + " " + word;
                if (font.width(candidate) <= maxPx) {
                    line.setLength(0);
                    line.append(candidate);
                    continue;
                }
                if (line.length() > 0) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                String remaining = word;
                while (remaining.length() > 0) {
                    if (font.width(remaining) <= maxPx) {
                        line.append(remaining);
                        break;
                    }
                    int low = 1;
                    int high = remaining.length();
                    while (low < high) {
                        int mid = (low + high + 1) / 2;
                        if (font.width(remaining.substring(0, mid)) <= maxPx) {
                            low = mid;
                        } else {
                            high = mid - 1;
                        }
                    }
                    if (low > 1 && Character.isHighSurrogate(remaining.charAt(low - 1))) {
                        low--;
                    }
                    lines.add(remaining.substring(0, low));
                    remaining = remaining.substring(low);
                }
            }
            if (line.length() > 0) {
                lines.add(line.toString());
            }
        }
        return lines;
    }

    public static int lineHeight() {
        return 10;
    }
}
