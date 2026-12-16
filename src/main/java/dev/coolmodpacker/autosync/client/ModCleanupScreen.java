package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModCleanupService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finds old mod files ending in .old and deletes the selected ones. This is a
 * permanent deletion: no zip archive and no trash entry is created.
 */
public class ModCleanupScreen extends BaseScreen {

    private static final class Entry {
        final ModCleanupService.Candidate candidate;
        boolean checked;

        Entry(ModCleanupService.Candidate candidate) {
            this.candidate = candidate;
            this.checked = true;
        }
    }

    private final Screen parent;
    private final State state;
    private final List<Entry> entries = new ArrayList<>();
    private volatile String status = "Поиск файлов .old...";
    private volatile boolean busy;
    private boolean started;
    private volatile Thread worker;
    private int generation;
    private int page;

    public ModCleanupScreen(Screen parent, State state) {
        super(UiText.literal("Очистка .old"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        buildList();
        buildButtons();
        if (!this.started && !this.busy) {
            startScan();
        }
    }

    private void startScan() {
        if (this.busy) {
            return;
        }
        this.started = true;
        this.busy = true;
        this.entries.clear();
        this.page = 0;
        this.status = "Поиск файлов .old...";
        final int myGeneration = ++this.generation;
        final Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            ModCleanupService.Scan scan = null;
            String error = null;
            try {
                scan = ModCleanupService.scan(gameDir, (text, done, total) ->
                    ModCleanupScreen.this.status = text);
            } catch (Exception exception) {
                error = message(exception);
            }
            ModCleanupService.Scan finalScan = scan;
            String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка: " + finalError;
                    } else if (finalScan.candidates.isEmpty()) {
                        this.status = "Файлов .old нет";
                    } else {
                        for (ModCleanupService.Candidate candidate : finalScan.candidates) {
                            this.entries.add(new Entry(candidate));
                        }
                        this.status = "Найдено файлов .old: " + this.entries.size();
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-old-scan");
        thread.setDaemon(true);
        this.worker = thread;
        thread.start();
    }

    private void buildList() {
        if (this.busy || this.entries.isEmpty()) {
            return;
        }
        int pageSize = pageSize();
        int pages = pageCount();
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        int width = Math.min(430, this.width - 40);
        int x = this.width / 2 - width / 2;
        int from = this.page * pageSize;
        int to = Math.min(this.entries.size(), from + pageSize);
        int maxChars = Math.max(20, width / 6 - 4);
        for (int i = from; i < to; i++) {
            Entry entry = this.entries.get(i);
            String label = (entry.checked ? "[x] " : "[ ] ") + entry.candidate.file
                + " | " + formatBytes(entry.candidate.size);
            addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.shortText(label, maxChars)), button -> {
                    entry.checked = !entry.checked;
                    this.rebuild();
                }).bounds(x, 66 + (i - from) * 22, width, 20).build());
        }
    }

    private void buildButtons() {
        int gap = 4;
        int bottom = this.height - 28;
        int width = Math.min(130, (this.width - 30 - gap * 3) / 4);
        int left = this.width / 2 - (width * 4 + gap * 3) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, bottom, width, 20).build());
        Button all = Buttons.builder(UiText.literal("Все"), button -> setAll(true))
            .bounds(left + width + gap, bottom, width, 20).build();
        all.active = !this.busy && !this.entries.isEmpty();
        addRenderableWidget(all);
        Button none = Buttons.builder(UiText.literal("Снять"), button -> setAll(false))
            .bounds(left + (width + gap) * 2, bottom, width, 20).build();
        none.active = !this.busy && selectedCount() > 0;
        addRenderableWidget(none);
        int selected = selectedCount();
        Button delete = Buttons.builder(UiText.literal(selected > 0
            ? "Удалить (" + selected + ")" : "Удалить"), button -> confirmDelete())
            .tooltip(UiText.literal("Удалить выбранные файлы .old навсегда"))
            .bounds(left + (width + gap) * 3, bottom, width, 20).build();
        delete.active = !this.busy && selected > 0;
        addRenderableWidget(delete);

        int navY = bottom - 24;
        int navWidth = Math.min(110, (this.width - 30 - gap * 4) / 5);
        int navLeft = this.width / 2 - (navWidth * 5 + gap * 4) / 2;
        Button previous = Buttons.builder(UiText.literal("◀"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(navLeft, navY, navWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        addRenderableWidget(Buttons.builder(
            UiText.literal("Стр. " + (this.page + 1) + " из " + pageCount()), button -> { })
            .bounds(navLeft + navWidth + gap, navY, navWidth * 2 + gap, 20).build());
        Button next = Buttons.builder(UiText.literal("▶"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(navLeft + (navWidth + gap) * 3, navY, navWidth, 20).build();
        next.active = this.page + 1 < pageCount();
        addRenderableWidget(next);
        Button scan = Buttons.builder(UiText.literal("Сканировать"), button -> {
            this.started = false;
            this.startScan();
            this.rebuild();
        }).bounds(navLeft + (navWidth + gap) * 4, navY, navWidth, 20).build();
        scan.active = !this.busy;
        addRenderableWidget(scan);
    }

    private void setAll(boolean value) {
        for (Entry entry : this.entries) {
            entry.checked = value;
        }
        this.rebuild();
    }

    private int selectedCount() {
        int count = 0;
        for (Entry entry : this.entries) {
            if (entry.checked) {
                count++;
            }
        }
        return count;
    }

    private long selectedBytes() {
        long bytes = 0;
        for (Entry entry : this.entries) {
            if (entry.checked) {
                bytes += entry.candidate.size;
            }
        }
        return bytes;
    }

    private void confirmDelete() {
        final List<String> names = new ArrayList<>();
        long bytes = 0;
        for (Entry entry : this.entries) {
            if (entry.checked) {
                names.add(entry.candidate.file);
                bytes += entry.candidate.size;
            }
        }
        if (names.isEmpty()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("Выбрано файлов: " + names.size() + " (" + formatBytes(bytes) + ").");
        int shown = 0;
        for (String name : names) {
            if (shown >= 6) {
                lines.add("… и ещё " + (names.size() - shown));
                break;
            }
            lines.add(name);
            shown++;
        }
        lines.add("Файлы .old будут удалены навсегда.");
        lines.add("Архив не создаётся, восстановить файлы нельзя.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Удаление .old", lines,
            "Удалить", "Назад",
            () -> startDelete(names),
            () -> ScreenUtil.setScreen(this)));
    }

    private void startDelete(List<String> names) {
        final Path gameDir = PlatformHelper.getInstance().getGameDir();
        ScreenUtil.setScreen(new ProgressScreen(this.parent, this.state, "Удаление .old", listener ->
            ModCleanupService.delete(gameDir, this.state, names, listener)));
    }

    private int pageSize() {
        return Math.max(1, (this.height - 156) / 22);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.entries.size() + size - 1) / size);
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Очистка старых файлов .old",
            this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        if (this.busy) {
            graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
                this.width / 2, 34, 0xFFAAAAAA);
            return;
        }
        int color = this.status != null && this.status.startsWith("Ошибка")
            ? 0xFFFF7777 : 0xFFAAAAAA;
        graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
            this.width / 2, 34, color);
        String hint;
        if (selectedCount() > 0) {
            hint = "Выбрано: " + selectedCount() + " из " + this.entries.size()
                + " • " + formatBytes(selectedBytes());
        } else {
            hint = "Файлы .old не загружаются игрой. Удаление освобождает место.";
        }
        graphics.centeredText(this.font, UiText.shortText(hint, maxChars),
            this.width / 2, 48, 0xFFCC88);
        if (this.entries.isEmpty()) {
            graphics.centeredText(this.font, "В папке mods нет файлов .old",
                this.width / 2, 82, 0xFF777777);
        }
        int pages = pageCount();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 66, 0xFF888888);
        }
    }

    @Override
    public void onClose() {
        this.generation++;
        Thread thread = this.worker;
        if (thread != null) {
            thread.interrupt();
        }
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }
}
