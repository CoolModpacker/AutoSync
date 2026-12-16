package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModTrashService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Trash for removed mod jars: list, restore one file or delete entries for
 * good. Files stay in autosync/removed until the player confirms cleanup.
 */
public class ModTrashScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final List<ModTrashService.Entry> entries = new ArrayList<>();
    private int selected = -1;
    private int page;
    private String status;

    public ModTrashScreen(Screen parent, State state) {
        this(parent, state, null);
    }

    public ModTrashScreen(Screen parent, State state, String status) {
        super(UiText.literal("Корзина"));
        this.parent = parent;
        this.state = state;
        this.status = status;
    }

    @Override
    protected void init() {
        reload();
        buildList();
        buildBottom();
    }

    private void reload() {
        this.entries.clear();
        try {
            this.entries.addAll(ModTrashService.list(PlatformHelper.getInstance().getGameDir()));
        } catch (Exception exception) {
            this.status = "Ошибка чтения корзины: " + message(exception);
        }
        int pages = pageCount();
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        if (this.selected >= this.entries.size()) {
            this.selected = -1;
        }
    }

    private void buildList() {
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(this.entries.size(), from + pageSize);
        int width = Math.min(430, this.width - 30);
        int left = this.width / 2 - width / 2;
        for (int i = from; i < to; i++) {
            final int index = i;
            ModTrashService.Entry entry = this.entries.get(i);
            addRenderableWidget(Buttons.builder(UiText.literal(rowLabel(entry, index, width)),
                button -> {
                    this.selected = index;
                    this.rebuild();
                }).bounds(left, 62 + (i - from) * 22, width, 20).build());
        }
    }

    private void buildBottom() {
        int gap = 4;
        int navY = this.height - 76;
        int navWidth = Math.min(130, (this.width - 30 - gap * 2) / 3);
        int navLeft = this.width / 2 - (navWidth * 3 + gap * 2) / 2;
        Button previous = Buttons.builder(UiText.literal("◀"), button -> {
            if (this.page > 0) {
                this.page--;
                this.selected = -1;
                this.rebuild();
            }
        }).bounds(navLeft, navY, navWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        addRenderableWidget(Buttons.builder(UiText.literal(
                "Стр. " + (this.page + 1) + " из " + pageCount()), button -> { })
            .bounds(navLeft + navWidth + gap, navY, navWidth, 20).build());
        Button next = Buttons.builder(UiText.literal("▶"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.selected = -1;
                this.rebuild();
            }
        }).bounds(navLeft + (navWidth + gap) * 2, navY, navWidth, 20).build();
        next.active = this.page + 1 < pageCount();
        addRenderableWidget(next);

        int actionWidth = Math.min(150, (this.width - 30 - gap * 2) / 3);
        int actionLeft = this.width / 2 - (actionWidth * 3 + gap * 2) / 2;
        Button restore = Buttons.builder(UiText.literal("Восстановить"), button ->
            restoreSelected())
            .bounds(actionLeft, this.height - 52, actionWidth, 20).build();
        restore.active = this.selected >= 0;
        addRenderableWidget(restore);
        Button delete = Buttons.builder(UiText.literal("Удалить"), button ->
            confirmDelete())
            .bounds(actionLeft + actionWidth + gap, this.height - 52, actionWidth, 20).build();
        delete.active = this.selected >= 0;
        addRenderableWidget(delete);
        Button purge = Buttons.builder(UiText.literal("Очистить"), button -> confirmPurge())
            .bounds(actionLeft + (actionWidth + gap) * 2, this.height - 52, actionWidth, 20)
            .build();
        purge.active = !this.entries.isEmpty();
        addRenderableWidget(purge);

        int backWidth = Math.min(200, this.width - 40);
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - backWidth / 2, this.height - 28, backWidth, 20).build());
    }

    private void restoreSelected() {
        if (this.selected < 0 || this.selected >= this.entries.size()) {
            return;
        }
        ModTrashService.Entry entry = this.entries.get(this.selected);
        try {
            Path restored = ModTrashService.restore(
                PlatformHelper.getInstance().getGameDir(), this.state, entry);
            this.status = "Файл возвращён в mods: " + restored.getFileName();
            this.selected = -1;
        } catch (Exception exception) {
            this.status = "Ошибка: " + message(exception);
        }
        this.rebuild();
    }

    private void confirmDelete() {
        if (this.selected < 0 || this.selected >= this.entries.size()) {
            return;
        }
        ModTrashService.Entry entry = this.entries.get(this.selected);
        List<String> lines = new ArrayList<>();
        lines.add("Файл: " + entry.name);
        lines.add("Запись: " + entry.stamp);
        lines.add("Файл будет удалён из корзины навсегда.");
        lines.add("Восстановить его после этого нельзя.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Удаление из корзины", lines,
            "Удалить", "Назад",
            () -> deleteSelected(entry),
            () -> ScreenUtil.setScreen(this)));
    }

    private void deleteSelected(ModTrashService.Entry entry) {
        String report;
        try {
            ModTrashService.delete(PlatformHelper.getInstance().getGameDir(), this.state, entry);
            report = "Удалено из корзины: " + entry.name;
        } catch (Exception exception) {
            report = "Ошибка: " + message(exception);
        }
        ScreenUtil.setScreen(new ModTrashScreen(this.parent, this.state, report));
    }

    private void confirmPurge() {
        if (this.entries.isEmpty()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("Записей в корзине: " + this.entries.size());
        lines.add("Все файлы корзины будут удалены навсегда.");
        lines.add("Восстановить их после этого нельзя.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Очистка корзины", lines,
            "Очистить", "Назад",
            () -> purge(),
            () -> ScreenUtil.setScreen(this)));
    }

    private void purge() {
        String report;
        try {
            int deleted = ModTrashService.purge(PlatformHelper.getInstance().getGameDir(),
                this.state);
            report = "Удалено из корзины: " + deleted;
        } catch (Exception exception) {
            report = "Ошибка: " + message(exception);
        }
        ScreenUtil.setScreen(new ModTrashScreen(this.parent, this.state, report));
    }

    private int pageSize() {
        return Math.max(1, (this.height - 162) / 22);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.entries.size() + size - 1) / size);
    }

    private String rowLabel(ModTrashService.Entry entry, int index, int width) {
        String text = (index == this.selected ? "[>] " : "[ ] ") + entry.name
            + " | " + entry.stamp + " | " + bytes(entry.size);
        return UiText.shortText(text, Math.max(20, width / 6 - 4));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Корзина", this.width / 2, 12, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        graphics.centeredText(this.font, "В корзине: " + this.entries.size(),
            this.width / 2, 30, 0xFFCC88);
        if (this.status != null) {
            int color = this.status.startsWith("Ошибка") ? 0xFF5555 : 0x55FF55;
            graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
                this.width / 2, 44, color);
        } else {
            graphics.centeredText(this.font,
                UiText.shortText("Выберите файл, чтобы вернуть его в mods или удалить",
                    maxChars),
                this.width / 2, 44, 0xFFAAAAAA);
        }
        if (this.entries.isEmpty()) {
            graphics.centeredText(this.font, "Корзина пуста", this.width / 2, 80, 0xFF777777);
            return;
        }
        if (this.selected >= 0 && this.selected < this.entries.size()) {
            ModTrashService.Entry entry = this.entries.get(this.selected);
            graphics.centeredText(this.font,
                UiText.shortText("Выбрано: " + entry.name + " | " + entry.stamp,
                    maxChars),
                this.width / 2, this.height - 96, 0xFFDDDDDD);
        }
    }

    private static String bytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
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
