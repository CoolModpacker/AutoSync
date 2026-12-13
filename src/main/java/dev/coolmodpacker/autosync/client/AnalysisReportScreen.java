package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class AnalysisReportScreen extends BaseScreen {

    private final Screen parent;
    private final AnalysisResult result;
    private String tab = "Проблемы";
    private int page;

    public AnalysisReportScreen(Screen parent, AnalysisResult result) {
        super(Component.literal("Отчёт анализа"));
        this.parent = parent;
        this.result = result;
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(120, (this.width - 30 - gap * 2) / 3);
        int left = this.width / 2 - (width * 3 + gap * 2) / 2;
        addRenderableWidget(Buttons.builder(Component.literal("Проблемы"), button -> {
            this.tab = "Проблемы";
            this.page = 0;
            this.rebuildWidgets();
        }).bounds(left, 30, width, 20).build());
        addRenderableWidget(Buttons.builder(Component.literal("Моды"), button -> {
            this.tab = "Моды";
            this.page = 0;
            this.rebuildWidgets();
        }).bounds(left + width + gap, 30, width, 20).build());
        addRenderableWidget(Buttons.builder(Component.literal("Обновления"), button -> {
            this.tab = "Обновления";
            this.page = 0;
            this.rebuildWidgets();
        }).bounds(left + (width + gap) * 2, 30, width, 20).build());

        int bottom = this.height - 28;
        int bottomWidth = Math.min(140, (this.width - 30) / 2);
        int bottomLeft = this.width / 2 - bottomWidth - 2;
        int pages = pages();
        Button previous = Buttons.builder(Component.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuildWidgets();
            }
        }).bounds(bottomLeft, bottom, bottomWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(Component.literal("Ещё"), button -> {
            if (this.page + 1 < pages) {
                this.page++;
                this.rebuildWidgets();
            }
        }).bounds(bottomLeft + bottomWidth + 4, bottom, bottomWidth, 20).build();
        next.active = this.page + 1 < pages;
        addRenderableWidget(next);
        addRenderableWidget(Buttons.builder(Component.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - 70, bottom - 24, 140, 20).build());
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Отчёт анализа — " + this.tab, this.width / 2, 14, 0xFFFFFF);
        List<String> lines = lines();
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(lines.size(), from + pageSize);
        int y = 58;
        for (int i = from; i < to; i++) {
            graphics.text(this.font, UiText.shortText(lines.get(i), 92), 20, y,
                color(lines.get(i)), false);
            y += 11;
        }
        if (lines.isEmpty()) {
            graphics.centeredText(this.font, "Нет данных", this.width / 2, 70, 0xFFAAAAAA);
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 58, 0xFFAAAAAA);
        }
    }

    private List<String> lines() {
        List<String> lines = new ArrayList<>();
        switch (this.tab) {
            case "Моды":
                for (AnalysisResult.ModInfo mod : this.result.mods) {
                    lines.add((mod.name == null ? mod.file : mod.name) + " [" + mod.modId + "] "
                        + (mod.version == null ? "" : mod.version) + " — " + mod.side);
                }
                break;
            case "Обновления":
                for (AnalysisResult.UpdateInfo update : this.result.updates) {
                    if (update.error != null) {
                        lines.add(update.modId + ": " + update.error);
                    } else {
                        lines.add(update.modId + ": " + update.currentVersion + " → "
                            + update.latestVersion + " (" + update.fileName + ")");
                    }
                }
                break;
            default:
                for (AnalysisResult.Issue issue : this.result.issues) {
                    lines.add("[" + issue.severity + "] " + issue.message
                        + (issue.file == null ? "" : " — " + issue.file));
                }
                break;
        }
        return lines;
    }

    private int color(String line) {
        if (line.startsWith("[error]")) {
            return 0xFF7777;
        }
        if (line.startsWith("[warn]")) {
            return 0xFFCC77;
        }
        return 0xFFDDDDDD;
    }

    private int pageSize() {
        return Math.max(4, (this.height - 120) / 11);
    }

    private int pages() {
        return Math.max(1, (lines().size() + pageSize() - 1) / pageSize());
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
