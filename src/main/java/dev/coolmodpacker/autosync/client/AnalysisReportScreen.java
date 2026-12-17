package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.DependencyGraph;
import dev.coolmodpacker.autosync.core.analyze.DependencyTree;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
//? if >=1.21.11 {
import net.minecraft.client.input.MouseButtonEvent;
//?}

import java.util.ArrayList;
import java.util.List;

public class AnalysisReportScreen extends BaseScreen {

    private static final int CONTENT_TOP = 58;
    private static final int ROW_HEIGHT = 11;

    private final Screen parent;
    private final AnalysisResult result;
    private final DependencyTree tree;
    private String tab = "Проблемы";
    private int page;

    public AnalysisReportScreen(Screen parent, AnalysisResult result) {
        super(UiText.literal("Отчёт анализа"));
        this.parent = parent;
        this.result = result;
        this.tree = DependencyTree.build(result);
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(100, (this.width - 30 - gap * 3) / 4);
        int left = this.width / 2 - (width * 4 + gap * 3) / 2;
        addTab("Проблемы", left, width, gap, 0);
        addTab("Моды", left, width, gap, 1);
        addTab("Дерево", left, width, gap, 2);
        addTab("Обновления", left, width, gap, 3);

        int bottom = this.height - 28;
        int bottomWidth = Math.min(140, (this.width - 30) / 2);
        int bottomLeft = this.width / 2 - bottomWidth - 2;
        int pages = pages();
        Button previous = Buttons.builder(UiText.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(bottomLeft, bottom, bottomWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(UiText.literal("Ещё"), button -> {
            if (this.page + 1 < pages) {
                this.page++;
                this.rebuild();
            }
        }).bounds(bottomLeft + bottomWidth + 4, bottom, bottomWidth, 20).build();
        next.active = this.page + 1 < pages;
        addRenderableWidget(next);
        if ("Дерево".equals(this.tab)) {
            int actionGap = 4;
            int actionW = Math.min(150, (this.width - 30 - actionGap) / 2);
            int actionLeft = this.width / 2 - actionW - actionGap / 2;
            addRenderableWidget(Buttons.builder(
                    UiText.literal(UiText.fit(this.font, "Открыть дерево", actionW - 8)),
                    button -> ScreenUtil.setScreen(new DependencyTreeScreen(this, this.result)))
                .bounds(actionLeft, bottom - 24, actionW, 20).build());
            addRenderableWidget(Buttons.builder(UiText.literal("Закрыть"), button ->
                ScreenUtil.setScreen(this.parent))
                .bounds(actionLeft + actionW + actionGap, bottom - 24, actionW, 20).build());
        } else {
            addRenderableWidget(Buttons.builder(UiText.literal("Закрыть"), button ->
                ScreenUtil.setScreen(this.parent))
                .bounds(this.width / 2 - 70, bottom - 24, 140, 20).build());
        }
    }

    private void addTab(String name, int left, int width, int gap, int index) {
        addRenderableWidget(Buttons.builder(UiText.literal(name), button -> {
            this.tab = name;
            this.page = 0;
            this.rebuild();
        }).bounds(left + (width + gap) * index, 30, width, 20).build());
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Отчёт анализа | " + this.tab,
            this.width / 2, 14, 0xFFFFFF);
        List<Line> lines = lines();
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(lines.size(), from + pageSize);
        int y = CONTENT_TOP;
        int hovered = hoveredRow(mouseX, mouseY, from, to, pageSize);
        for (int i = from; i < to; i++) {
            Line line = lines.get(i);
            if (i - from == hovered && line.mod != null) {
                graphics.fill(18, y - 1, this.width - 18, y + 9, 0x33FFFFFF);
            }
            graphics.text(this.font, UiText.shortText(line.text, maxChars()), 20, y,
                line.color, false);
            y += ROW_HEIGHT;
        }
        if (lines.isEmpty()) {
            graphics.centeredText(this.font, "Нет данных", this.width / 2, 70, 0xFFAAAAAA);
        }
        if ("Моды".equals(this.tab) && !lines.isEmpty()) {
            graphics.centeredText(this.font,
                "Нажмите на мод, чтобы открыть карточку",
                this.width / 2, this.height - 70, 0xFF888888);
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 58, 0xFFAAAAAA);
        }
    }

    private int hoveredRow(int mouseX, int mouseY, int from, int to, int pageSize) {
        if (mouseX < 18 || mouseX > this.width - 18 || mouseY < CONTENT_TOP
            || mouseY >= CONTENT_TOP + pageSize * ROW_HEIGHT) {
            return -1;
        }
        int row = (mouseY - CONTENT_TOP) / ROW_HEIGHT;
        return from + row < to ? row : -1;
    }

    //? if >=1.21.11 {
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        return handleClick(event.x(), event.y(), event.button());
    }
    //?} else {
    /*@Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        return handleClick(mouseX, mouseY, button);
    }
    *///?}

    private boolean handleClick(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        List<Line> lines = lines();
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(lines.size(), from + pageSize);
        int row = hoveredRow((int) mouseX, (int) mouseY, from, to, pageSize);
        if (row < 0) {
            return false;
        }
        int index = from + row;
        if (index < 0 || index >= lines.size() || lines.get(index).mod == null) {
            return false;
        }
        ScreenUtil.setScreen(new ModCardScreen(this, this.result, this.tree,
            lines.get(index).mod));
        return true;
    }

    private List<Line> lines() {
        List<Line> lines = new ArrayList<>();
        switch (this.tab) {
            case "Моды":
                for (AnalysisResult.ModInfo mod : this.result.mods) {
                    lines.add(new Line(DependencyTree.displayName(mod) + " [" + text(mod.modId) + "] "
                        + text(mod.version) + " | " + text(mod.side), mod, 0xFFDDDDDD));
                }
                break;
            case "Дерево":
                graphSummaryLines(lines);
                break;
            case "Обновления":
                for (AnalysisResult.UpdateInfo update : this.result.updates) {
                    if (update.error != null) {
                        lines.add(new Line(update.modId + ": " + update.error, null, 0xFFFF7777));
                    } else {
                        lines.add(new Line(update.modId + ": " + text(update.currentVersion)
                            + " -> " + text(update.latestVersion) + " (" + text(update.fileName)
                            + ")", null, 0xFFDDDDDD));
                    }
                }
                break;
            default:
                for (AnalysisResult.Issue issue : this.result.issues) {
                    lines.add(new Line("[" + issue.severity + "] " + issue.message
                        + (issue.file == null ? "" : " | " + issue.file), null,
                        color(issue.severity)));
                }
                break;
        }
        return lines;
    }

    private void graphSummaryLines(List<Line> lines) {
        DependencyGraph graph = DependencyGraph.build(this.result);
        int conflicts = 0;
        for (DependencyGraph.Edge edge : graph.edges()) {
            if (edge.type == DependencyGraph.EdgeType.CONFLICT) {
                conflicts++;
            }
        }
        int missing = graph.missingNodes().size();
        lines.add(new Line("Модов: " + graph.installedNodes().size()
            + " • узлов: " + graph.nodes().size()
            + " • связей: " + graph.edges().size(), null, 0xFFFFFFFF));
        lines.add(new Line("Обязательных связей: " + graph.requiredEdges()
            + " • опциональных: " + graph.optionalEdges()
            + " • конфликтов: " + conflicts, null, 0xFFDDDDDD));
        lines.add(new Line("Корней леса: " + graph.forestRoots().size()
            + " • общих узлов: " + graph.sharedCount()
            + " • тем: " + graph.topics().size(), null, 0xFFDDDDDD));
        lines.add(new Line("Отсутствующих зависимостей: " + missing
            + " • проблем: " + graph.problemCount(), null,
            missing > 0 || graph.problemCount() > 0 ? 0xFFFFCC77 : 0x55FF55));
        lines.add(new Line("Отсутствующие зависимости не устанавливаются из AM.",
            null, 0xFFAAAAAA));
        lines.add(new Line("Для установки используйте UPD → «Зависимости».",
            null, 0xFFAAAAAA));
        lines.add(new Line("Дерево, схема и список открываются кнопкой ниже.",
            null, 0xFFAAAAAA));
    }

    private int color(String severity) {
        if ("error".equalsIgnoreCase(severity)) {
            return 0xFFFF7777;
        }
        if ("warn".equalsIgnoreCase(severity)) {
            return 0xFFFFCC77;
        }
        return 0xFFDDDDDD;
    }

    private int pageSize() {
        return Math.max(4, (this.height - 120) / ROW_HEIGHT);
    }

    private int pages() {
        return Math.max(1, (lines().size() + pageSize() - 1) / pageSize());
    }

    private int maxChars() {
        return Math.max(30, this.width / 6 - 4);
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class Line {
        private final String text;
        private final AnalysisResult.ModInfo mod;
        private final int color;

        private Line(String text, AnalysisResult.ModInfo mod, int color) {
            this.text = text;
            this.mod = mod;
            this.color = color;
        }
    }
}
