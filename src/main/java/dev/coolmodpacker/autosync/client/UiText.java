package dev.coolmodpacker.autosync.client;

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
}
