package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModUpdater;
import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.Analyzer;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks local mods against Modrinth and lets the player pick which updates
 * to install with checkboxes. Selected jars are verified by SHA-512 and
 * backed up before replacement.
 */
public class ModUpdatesScreen extends BaseScreen {

    private static final class Entry {
        final AnalysisResult.UpdateInfo update;
        final String label;
        boolean checked;

        Entry(AnalysisResult.UpdateInfo update, String label) {
            this.update = update;
            this.label = label;
        }
    }

    private final Screen parent;
    private final State state;
    private final List<Entry> entries = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();
    private AnalysisResult result;
    private volatile String status = "Проверка обновлений модов...";
    private volatile long progressDone;
    private volatile long progressTotal = -1;
    private boolean busy;
    private boolean checkStarted;
    private volatile Thread checkThread;
    private int generation;
    private int page;

    public ModUpdatesScreen(Screen parent, State state) {
        super(UiText.literal("Обновления модов"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        if (!this.checkStarted && !this.busy) {
            startCheck();
        }
        buildList();
        buildBottom();
    }

    private void startCheck() {
        this.busy = true;
        this.checkStarted = true;
        this.result = null;
        this.entries.clear();
        this.failed.clear();
        this.status = "Сканирование mods...";
        this.progressDone = 0;
        this.progressTotal = -1;
        int myGeneration = ++this.generation;
        PlatformHelper platform = PlatformHelper.getInstance();
        Path gameDir = platform.getGameDir();
        String loader = platform.getPlatformName();
        String gameVersion = platform.getMinecraftVersion();
        Thread thread = new Thread(() -> {
            AnalysisResult scanned = null;
            String error = null;
            try {
                scanned = Analyzer.scan(gameDir, new ProgressListener() {
                    @Override
                    public void update(String message, long done, long total) {
                        ModUpdatesScreen.this.status = message;
                        ModUpdatesScreen.this.progressDone = done;
                        ModUpdatesScreen.this.progressTotal = total;
                    }
                });
                ModrinthClient.checkUpdates(scanned, loader, gameVersion, new ProgressListener() {
                    @Override
                    public void update(String message, long done, long total) {
                        ModUpdatesScreen.this.status = message;
                        ModUpdatesScreen.this.progressDone = done;
                        ModUpdatesScreen.this.progressTotal = total;
                    }
                });
            } catch (Exception exception) {
                error = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            }
            AnalysisResult finalScanned = scanned;
            String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка проверки: " + finalError;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                        return;
                    }
                    fillEntries(finalScanned);
                    int count = this.entries.size();
                    if (count == 0) {
                        if (finalScanned != null && finalScanned.stats.total == 0) {
                            this.status = "В папке mods нет модов";
                        } else {
                            this.status = "Обновлений не найдено"
                                + (this.failed.isEmpty() ? "" : " • не проверено: " + this.failed.size());
                        }
                    } else {
                        this.status = "Доступно обновлений: " + count
                            + (this.failed.isEmpty() ? "" : " • не проверено: " + this.failed.size());
                    }
                    this.page = 0;
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-mod-update-check");
        thread.setDaemon(true);
        this.checkThread = thread;
        thread.start();
    }

    private void fillEntries(AnalysisResult scanned) {
        if (scanned == null) {
            return;
        }
        this.result = scanned;
        for (AnalysisResult.UpdateInfo update : scanned.updates) {
            if (update == null) {
                continue;
            }
            if (update.error != null
                || update.downloadUrl == null || update.downloadUrl.trim().isEmpty()
                || update.sha512 == null || update.sha512.trim().isEmpty()
                || update.fileName == null || update.fileName.trim().isEmpty()) {
                String reason = update.error != null ? update.error : "нет файла на Modrinth";
                this.failed.add((update.modId == null ? "мод" : update.modId) + ": " + reason);
                continue;
            }
            this.entries.add(new Entry(update, labelFor(scanned, update)));
        }
    }

    private static String labelFor(AnalysisResult analysis, AnalysisResult.UpdateInfo update) {
        String name = null;
        if (update.localFile != null) {
            for (AnalysisResult.ModInfo mod : analysis.mods) {
                if (update.localFile.equals(mod.file)) {
                    name = displayName(mod);
                    break;
                }
            }
        }
        if (name == null && update.modId != null) {
            for (AnalysisResult.ModInfo mod : analysis.mods) {
                if (update.modId.equalsIgnoreCase(mod.modId)) {
                    name = displayName(mod);
                    break;
                }
            }
        }
        if (name == null) {
            name = update.modId == null ? "Мод" : update.modId;
        }
        return name;
    }

    private static String displayName(AnalysisResult.ModInfo mod) {
        if (mod.name != null && !mod.name.trim().isEmpty()) {
            return mod.name;
        }
        if (mod.modId != null && !mod.modId.trim().isEmpty()) {
            return mod.modId;
        }
        return mod.file == null ? "Мод" : mod.file;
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
        int from = this.page * pageSize;
        int to = Math.min(this.entries.size(), from + pageSize);
        int width = Math.min(430, this.width - 40);
        int x = this.width / 2 - width / 2;
        for (int i = from; i < to; i++) {
            Entry entry = this.entries.get(i);
            addRenderableWidget(Buttons.builder(UiText.literal(rowLabel(entry, width)), button -> {
                entry.checked = !entry.checked;
                this.rebuild();
            }).bounds(x, 54 + (i - from) * 22, width, 20).build());
        }
    }

    private void buildBottom() {
        int gap = 4;
        int bottom = this.height - 28;
        int row1 = bottom - 24;

        int width3 = Math.min(180, (this.width - 30 - gap * 2) / 3);
        int left3 = this.width / 2 - (width3 * 3 + gap * 2) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left3, bottom, width3, 20).build());
        int selectedCount = selectedCount();
        Button apply = Buttons.builder(UiText.literal(selectedCount > 0
            ? "Обновить (" + selectedCount + ")" : "Обновить выбранные"), button -> confirmUpdate())
            .bounds(left3 + width3 + gap, bottom, width3, 20).build();
        apply.active = !this.busy && selectedCount > 0;
        addRenderableWidget(apply);
        Button recheck = Buttons.builder(UiText.literal("Проверить снова"), button -> {
            if (this.busy) {
                return;
            }
            this.checkStarted = false;
            this.busy = false;
            this.result = null;
            this.entries.clear();
            this.failed.clear();
            this.page = 0;
            this.rebuild();
        }).bounds(left3 + (width3 + gap) * 2, bottom, width3, 20).build();
        recheck.active = !this.busy;
        addRenderableWidget(recheck);

        int width4 = Math.min(150, (this.width - 30 - gap * 3) / 4);
        int left4 = this.width / 2 - (width4 * 4 + gap * 3) / 2;
        Button previous = Buttons.builder(UiText.literal("◀"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(left4, row1, width4, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button all = Buttons.builder(UiText.literal("Все"), button -> setAll(true))
            .bounds(left4 + width4 + gap, row1, width4, 20).build();
        all.active = !this.busy && !this.entries.isEmpty();
        addRenderableWidget(all);
        Button none = Buttons.builder(UiText.literal("Снять"), button -> setAll(false))
            .bounds(left4 + (width4 + gap) * 2, row1, width4, 20).build();
        none.active = !this.busy && selectedCount > 0;
        addRenderableWidget(none);
        Button next = Buttons.builder(UiText.literal("▶"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(left4 + (width4 + gap) * 3, row1, width4, 20).build();
        next.active = this.page + 1 < pageCount();
        addRenderableWidget(next);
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

    private int pageSize() {
        return Math.max(1, (this.height - 130) / 22);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.entries.size() + size - 1) / size);
    }

    private String rowLabel(Entry entry, int width) {
        String text = (entry.checked ? "[x] " : "[ ] ") + entry.label + ": "
            + text(entry.update.currentVersion) + " → " + text(entry.update.latestVersion);
        return UiText.shortText(text, Math.max(20, width / 6 - 4));
    }

    private void confirmUpdate() {
        List<AnalysisResult.UpdateInfo> chosen = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        for (Entry entry : this.entries) {
            if (!entry.checked) {
                continue;
            }
            chosen.add(entry.update);
            if (lines.size() < 8) {
                lines.add(entry.label + ": " + text(entry.update.currentVersion)
                    + " → " + text(entry.update.latestVersion));
            }
        }
        if (chosen.isEmpty()) {
            return;
        }
        List<String> message = new ArrayList<>();
        message.add("Выбрано модов: " + chosen.size());
        message.addAll(lines);
        if (chosen.size() > lines.size()) {
            message.add("… и ещё " + (chosen.size() - lines.size()));
        }
        message.add("Старые jar будут сохранены в autosync/backups.");
        message.add("После замены файлов игру нужно перезапустить.");
        AnalysisResult captured = this.result;
        ScreenUtil.setScreen(new ConfirmScreen(this, "Обновление модов", message, "Обновить", "Назад",
            () -> startUpdate(captured, chosen), () -> ScreenUtil.setScreen(this)));
    }

    private void startUpdate(AnalysisResult analysis, List<AnalysisResult.UpdateInfo> chosen) {
        PlatformHelper platform = PlatformHelper.getInstance();
        Screen returnScreen = new ModUpdatesScreen(this.parent, this.state);
        ScreenUtil.setScreen(new ProgressScreen(returnScreen, this.state, "Обновление модов", listener ->
            ModUpdater.apply(platform, this.state, analysis, chosen, listener)));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Обновления модов", this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        String message = this.status;
        int color = 0xFFAAAAAA;
        if (message != null) {
            if (message.startsWith("Ошибка")) {
                color = 0xFF5555;
            } else if (!this.busy && this.entries.isEmpty() && message.startsWith("Обновлений не найдено")) {
                color = 0x55FF55;
            }
            graphics.centeredText(this.font, UiText.shortText(message, maxChars),
                this.width / 2, 30, color);
        }
        if (this.busy) {
            int barWidth = Math.min(220, this.width - 60);
            int x = this.width / 2 - barWidth / 2;
            int y = 60;
            int filled = barWidth / 3;
            if (this.progressTotal > 0) {
                filled = (int) Math.min(barWidth,
                    (long) barWidth * this.progressDone / this.progressTotal);
            }
            graphics.fill(x - 1, y - 1, x + barWidth + 1, y + 7, 0xFF000000);
            graphics.fill(x, y, x + barWidth, y + 6, 0xFF444444);
            graphics.fill(x, y, x + filled, y + 6, 0xFF55FF55);
            graphics.centeredText(this.font,
                UiText.shortText("Сканирование и запросы к Modrinth, это может занять несколько минут",
                    maxChars),
                this.width / 2, y + 16, 0xFF777777);
            return;
        }
        if (this.entries.isEmpty() && !this.failed.isEmpty()) {
            graphics.centeredText(this.font,
                UiText.shortText("Не проверено: " + this.failed.get(0), maxChars),
                this.width / 2, 48, 0xFFCC77);
        }
        if (!this.entries.isEmpty()) {
            graphics.centeredText(this.font,
                UiText.shortText("Отметьте моды галочками и нажмите «Обновить»", maxChars),
                this.width / 2, 42, 0xFFCC88);
            int pages = pageCount();
            String info = "Выбрано: " + selectedCount() + " из " + this.entries.size()
                + (pages > 1 ? " • Страница " + (this.page + 1) + " из " + pages : "");
            graphics.centeredText(this.font, UiText.shortText(info, maxChars),
                this.width / 2, this.height - 66, 0xFFAAAAAA);
        }
    }

    @Override
    public void onClose() {
        this.generation++;
        Thread thread = this.checkThread;
        if (thread != null) {
            thread.interrupt();
        }
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }
}
