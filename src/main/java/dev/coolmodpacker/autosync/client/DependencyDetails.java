package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.DependencyGraph;
import net.minecraft.client.gui.Font;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Shared read-only detail lines for one graph node or topic. Lines can carry
 * a node or topic key, so both the side panel and the full detail screen can
 * turn them into navigation links.
 */
final class DependencyDetails {

    static final int COLOR_TEXT = 0xFFDDDDDD;
    static final int COLOR_MUTED = 0xFFAAAAAA;
    static final int COLOR_HEADING = 0xFFFFDD88;
    static final int COLOR_ACCENT = 0xFF88CCFF;
    static final int COLOR_OK = 0xFF77DD88;
    static final int COLOR_WARN = 0xFFFFCC55;
    static final int COLOR_ERROR = 0xFFFF6666;

    static final class Line {
        final String text;
        final int color;
        final String nodeKey;
        final String topicKey;

        Line(String text, int color, String nodeKey, String topicKey) {
            this.text = text == null ? "" : text;
            this.color = color;
            this.nodeKey = nodeKey;
            this.topicKey = topicKey;
        }

        boolean clickable() {
            return this.nodeKey != null || this.topicKey != null;
        }
    }

    private DependencyDetails() {
    }

    static int statusColor(DependencyGraph.Status status) {
        if (status == DependencyGraph.Status.ERROR) {
            return COLOR_ERROR;
        }
        return status == DependencyGraph.Status.WARN ? COLOR_WARN : COLOR_OK;
    }

    static int severityColor(DependencyGraph.Topic topic) {
        if (topic == null) {
            return COLOR_MUTED;
        }
        if (topic.severity == DependencyGraph.Status.ERROR) {
            return COLOR_ERROR;
        }
        if (topic.severity == DependencyGraph.Status.WARN) {
            return COLOR_WARN;
        }
        return topic.kind == DependencyGraph.TopicKind.SHARED ? COLOR_ACCENT : COLOR_OK;
    }

    static String sideLabel(String side) {
        if (side == null) {
            return "неизвестно";
        }
        if ("client".equalsIgnoreCase(side)) {
            return "клиент";
        }
        if ("server".equalsIgnoreCase(side)) {
            return "сервер";
        }
        if ("both".equalsIgnoreCase(side)) {
            return "клиент и сервер";
        }
        return side;
    }

    static String edgeShortLabel(DependencyGraph.EdgeType type) {
        if (type == DependencyGraph.EdgeType.OPTIONAL) {
            return "опционально";
        }
        return type == DependencyGraph.EdgeType.CONFLICT ? "конфликт" : "требует";
    }

    static List<Line> build(DependencyGraph graph, DependencyGraph.Node node,
                            DependencyGraph.Topic topic, Font font, int maxWidth) {
        List<Line> lines = new ArrayList<>();
        if (topic != null) {
            buildTopic(topic, font, maxWidth, lines);
        } else if (node != null) {
            buildNode(node, font, maxWidth, lines);
        }
        return lines;
    }

    private static void buildNode(DependencyGraph.Node node, Font font, int maxWidth,
                                  List<Line> lines) {
        int statusColor = statusColor(node.status);
        String note = node.note == null || node.note.trim().isEmpty()
            ? node.statusText : node.note;
        addWrapped(lines, note, statusColor, font, maxWidth);
        if (node.missing) {
            addWrapped(lines,
                "Установить зависимость можно в UPD → «Зависимости». AM только показывает данные и ничего не меняет.",
                COLOR_WARN, font, maxWidth);
        }
        if (node.shared) {
            addWrapped(lines, "Общая зависимость: используется несколькими модами.",
                COLOR_ACCENT, font, maxWidth);
        }

        String id = node.modId == null || node.modId.trim().isEmpty() ? "нет" : node.modId;
        addWrapped(lines, "ID: " + id, COLOR_MUTED, font, maxWidth);
        addWrapped(lines, "Версия: " + value(node.version), COLOR_MUTED, font, maxWidth);
        addWrapped(lines, "Сторона: " + sideLabel(node.side), COLOR_MUTED, font, maxWidth);
        if (node.loader != null) {
            addWrapped(lines, "Загрузчик: " + node.loader, COLOR_MUTED, font, maxWidth);
        }
        if (node.file != null) {
            addWrapped(lines, "Файл: " + node.file, COLOR_MUTED, font, maxWidth);
        }

        lines.add(new Line("", COLOR_MUTED, null, null));
        List<DependencyGraph.Edge> outgoing = new ArrayList<>(node.dependencies());
        Collections.sort(outgoing, new Comparator<DependencyGraph.Edge>() {
            @Override
            public int compare(DependencyGraph.Edge first, DependencyGraph.Edge second) {
                int left = edgeRank(first.type);
                int right = edgeRank(second.type);
                if (left != right) {
                    return left - right;
                }
                return DependencyGraph.displayName(first.to)
                    .compareToIgnoreCase(DependencyGraph.displayName(second.to));
            }
        });
        if (outgoing.isEmpty()) {
            addWrapped(lines, "Зависимости: нет", COLOR_MUTED, font, maxWidth);
        } else {
            addWrapped(lines, "Зависимости (" + outgoing.size() + "):",
                COLOR_HEADING, font, maxWidth);
            for (DependencyGraph.Edge edge : outgoing) {
                String prefix = edge.type == DependencyGraph.EdgeType.CONFLICT ? "! "
                    : edge.type == DependencyGraph.EdgeType.OPTIONAL ? "~> " : "-> ";
                String label = edge.type == DependencyGraph.EdgeType.CONFLICT ? "конфликт"
                    : edge.type == DependencyGraph.EdgeType.OPTIONAL ? "опционально" : "требует";
                String suffix = edge.to.status == DependencyGraph.Status.OK
                    && !edge.cycle ? "" : " • " + edge.to.statusText;
                if (edge.cycle) {
                    suffix += " • цикл";
                }
                String text = UiText.fit(font,
                    prefix + DependencyGraph.displayName(edge.to) + " • " + label + suffix,
                    maxWidth);
                int color = linkColor(edge);
                lines.add(new Line(text, color, edge.to.key, null));
            }
        }

        List<DependencyGraph.Edge> incoming = new ArrayList<>(node.dependents());
        Collections.sort(incoming, new Comparator<DependencyGraph.Edge>() {
            @Override
            public int compare(DependencyGraph.Edge first, DependencyGraph.Edge second) {
                int left = edgeRank(first.type);
                int right = edgeRank(second.type);
                if (left != right) {
                    return left - right;
                }
                return DependencyGraph.displayName(first.from)
                    .compareToIgnoreCase(DependencyGraph.displayName(second.from));
            }
        });
        if (!incoming.isEmpty()) {
            lines.add(new Line("", COLOR_MUTED, null, null));
            addWrapped(lines, "Кто зависит (" + incoming.size() + "):",
                COLOR_HEADING, font, maxWidth);
            for (DependencyGraph.Edge edge : incoming) {
                String prefix = edge.type == DependencyGraph.EdgeType.CONFLICT ? "! " : "<- ";
                String label = edge.type == DependencyGraph.EdgeType.CONFLICT ? "конфликт"
                    : edge.type == DependencyGraph.EdgeType.OPTIONAL ? "опционально" : "зависит";
                String text = UiText.fit(font,
                    prefix + DependencyGraph.displayName(edge.from) + " • " + label,
                    maxWidth);
                int color = edge.type == DependencyGraph.EdgeType.CONFLICT ? COLOR_ERROR
                    : edge.from.status == DependencyGraph.Status.OK ? COLOR_TEXT
                    : statusColor(edge.from.status);
                lines.add(new Line(text, color, edge.from.key, null));
            }
        }

        List<DependencyGraph.Topic> topics = node.topics();
        if (!topics.isEmpty()) {
            lines.add(new Line("", COLOR_MUTED, null, null));
            addWrapped(lines, "Связанные темы (" + topics.size() + "):",
                COLOR_HEADING, font, maxWidth);
            for (DependencyGraph.Topic item : topics) {
                String text = UiText.fit(font,
                    "Тема: " + item.title + " [" + item.pill + "]", maxWidth);
                lines.add(new Line(text, severityColor(item), null, item.key));
            }
        }
    }

    private static void buildTopic(DependencyGraph.Topic topic, Font font, int maxWidth,
                                   List<Line> lines) {
        addWrapped(lines, topic.note, severityColor(topic), font, maxWidth);
        List<DependencyGraph.Node> nodes = topic.nodes;
        if (!nodes.isEmpty()) {
            lines.add(new Line("", COLOR_MUTED, null, null));
            addWrapped(lines, "Связанные узлы (" + nodes.size() + "):",
                COLOR_HEADING, font, maxWidth);
            for (DependencyGraph.Node node : nodes) {
                String version = node.version == null || node.version.trim().isEmpty()
                    ? "" : " • " + node.version;
                String text = UiText.fit(font,
                    "-> " + DependencyGraph.displayName(node) + " [" + node.statusText + "]"
                        + version, maxWidth);
                int color = node.status == DependencyGraph.Status.OK ? COLOR_TEXT
                    : statusColor(node.status);
                lines.add(new Line(text, color, node.key, null));
            }
        }
    }

    private static int linkColor(DependencyGraph.Edge edge) {
        if (edge.type == DependencyGraph.EdgeType.CONFLICT || edge.cycle
            || edge.to.missing) {
            return COLOR_ERROR;
        }
        if (edge.to.status == DependencyGraph.Status.ERROR) {
            return COLOR_ERROR;
        }
        if (edge.to.status == DependencyGraph.Status.WARN) {
            return COLOR_WARN;
        }
        return edge.type == DependencyGraph.EdgeType.OPTIONAL ? COLOR_MUTED : COLOR_TEXT;
    }

    private static int edgeRank(DependencyGraph.EdgeType type) {
        if (type == DependencyGraph.EdgeType.REQUIRED) {
            return 0;
        }
        return type == DependencyGraph.EdgeType.OPTIONAL ? 1 : 2;
    }

    private static void addWrapped(List<Line> lines, String text, int color, Font font,
                                   int maxWidth) {
        for (String part : UiText.wrap(font, text, Math.max(20, maxWidth))) {
            lines.add(new Line(part, color, null, null));
        }
    }

    private static String value(String text) {
        return text == null || text.trim().isEmpty() ? "нет" : text.trim();
    }

    static String bytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }
}
