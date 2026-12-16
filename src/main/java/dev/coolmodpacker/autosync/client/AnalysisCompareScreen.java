package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisHistory;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only comparison of two analysis snapshots.
 */
public class AnalysisCompareScreen extends BaseScreen {

    private final Screen parent;
    private final String older;
    private final String newer;
    private final List<String> lines;
    private int page;

    public AnalysisCompareScreen(Screen parent, String older, String newer,
                                 AnalysisHistory.Comparison comparison) {
        super(UiText.literal("Сравнение снимков"));
        this.parent = parent;
        this.older = older;
        this.newer = newer;
        this.lines = comparison == null ? new ArrayList<>() : new ArrayList<>(comparison.lines);
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(140, (this.width - 30 - gap) / 2);
        int left = this.width / 2 - width - gap / 2;
        Button previous = Buttons.builder(UiText.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(left, this.height - 52, width, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(UiText.literal("Ещё"), button -> {
            if (this.page + 1 < pages()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(left + width + gap, this.height - 52, width, 20).build();
        next.active = this.page + 1 < pages();
        addRenderableWidget(next);
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - 70, this.height - 28, 140, 20).build());
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Сравнение снимков", this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        graphics.centeredText(this.font, "A: " + UiText.shortText(text(this.older), maxChars),
            this.width / 2, 30, 0xFFAAAAAA);
        graphics.centeredText(this.font, "B: " + UiText.shortText(text(this.newer), maxChars),
            this.width / 2, 42, 0xFFAAAAAA);
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(this.lines.size(), from + pageSize);
        int y = 60;
        for (int i = from; i < to; i++) {
            String line = this.lines.get(i);
            graphics.text(this.font, UiText.shortText(line, maxChars), 20, y,
                color(line), false);
            y += 11;
        }
        if (this.lines.isEmpty()) {
            graphics.centeredText(this.font, "Нет данных для сравнения",
                this.width / 2, 80, 0xFF777777);
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 66, 0xFF888888);
        }
    }

    private int pageSize() {
        return Math.max(4, (this.height - 136) / 11);
    }

    private int pages() {
        return Math.max(1, (this.lines.size() + pageSize() - 1) / pageSize());
    }

    private static int color(String line) {
        if (line == null) {
            return 0xFFDDDDDD;
        }
        if (line.startsWith("Добавлен:")) {
            return 0xFF55FF55;
        }
        if (line.startsWith("Удалён:")) {
            return 0xFFFF7777;
        }
        if (line.startsWith("Версия:") || line.startsWith("Сторона:")
            || line.startsWith("Файл:")) {
            return 0xFFFFCC77;
        }
        if (line.startsWith("Снимок") || line.startsWith("Изменений")) {
            return 0xFFAAAAAA;
        }
        return 0xFFDDDDDD;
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
}
