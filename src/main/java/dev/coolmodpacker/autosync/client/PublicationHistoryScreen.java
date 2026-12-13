package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.HistoryService;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Public version history of the local pack: history/<version>.json. Every
 * entry lists added, removed and updated mods plus changed config files.
 */
public class PublicationHistoryScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final List<HistoryService.HistoryEntry> entries = new ArrayList<>();
    private String status;
    private int page;

    public PublicationHistoryScreen(Screen parent, State state) {
        super(Component.literal("История версий"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        load();
        int bottom = this.height - 28;
        int gap = 4;
        int width = Math.min(140, (this.width - 30) / 3);
        int left = this.width / 2 - (width * 3 + gap * 2) / 2;
        Button previous = Buttons.builder(Component.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuildWidgets();
            }
        }).bounds(left, bottom, width, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(Component.literal("Ещё"), button -> {
            if (this.page + 1 < pages()) {
                this.page++;
                this.rebuildWidgets();
            }
        }).bounds(left + width + gap, bottom, width, 20).build();
        next.active = this.page + 1 < pages();
        addRenderableWidget(next);
        addRenderableWidget(Buttons.builder(Component.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left + (width + gap) * 2, bottom, width, 20).build());
    }

    private void load() {
        this.entries.clear();
        try {
            Path gameDir = PlatformHelper.getInstance().getGameDir();
            this.entries.addAll(HistoryService.list(gameDir));
            this.status = this.entries.isEmpty()
                ? "История пуста. Она заполняется при публикации."
                : "Версий в истории: " + this.entries.size();
        } catch (Exception exception) {
            this.status = "Не удалось прочитать историю: " + message(exception);
        }
    }

    private int pageSize() {
        return Math.max(2, Math.min(7, (this.height - 120) / 48));
    }

    private int pages() {
        return Math.max(1, (this.entries.size() + pageSize() - 1) / pageSize());
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "ИСТОРИЯ ВЕРСИЙ", this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, UiText.shortText(this.status, 78),
            this.width / 2, 34, 0xFFAAAAAA);
        if (this.entries.isEmpty()) {
            graphics.centeredText(this.font, "Здесь появятся изменения модов и конфигов.",
                this.width / 2, 80, 0xFF888888);
            return;
        }
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(this.entries.size(), from + pageSize);
        int y = 52;
        for (int i = from; i < to; i++) {
            HistoryService.HistoryEntry entry = this.entries.get(i);
            graphics.text(this.font, "Версия " + safe(entry.version), 20, y, 0xFFFFFFFF, false);
            String date = entry.publishedAt == null ? "дата неизвестна"
                : UiText.shortText(entry.publishedAt.replace('T', ' '), 19);
            graphics.text(this.font, date, this.width - 20 - this.font.width(date), y, 0xFF888888, false);
            y += 11;
            String summary = "Модов: " + size(entry.mods)
                + " • добавлено: " + size(entry.added)
                + " • обновлено: " + size(entry.updated)
                + " • удалено: " + size(entry.removed);
            graphics.text(this.font, UiText.shortText(summary, 82), 24, y, 0xFFCCCCCC, false);
            y += 11;
            if (entry.configChanges != null && !entry.configChanges.isEmpty()) {
                graphics.text(this.font, UiText.shortText("Изменены конфиги: "
                    + String.join(", ", entry.configChanges), 82), 24, y, 0xFFAAAAAA, false);
                y += 11;
            }
            if (entry.updated != null) {
                for (HistoryService.ModUpdate update : entry.updated) {
                    if (y > this.height - 46) {
                        break;
                    }
                    graphics.text(this.font, UiText.shortText("  " + update.id + ": "
                        + update.from + " → " + update.to, 80), 28, y, 0xFF9FD3FF, false);
                    y += 10;
                }
            }
            y += 8;
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 42, 0xFFAAAAAA);
        }
    }

    private static int size(List<?> list) {
        return list == null ? 0 : list.size();
    }

    private static String safe(String value) {
        return value == null ? "?" : value;
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
