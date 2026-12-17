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
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks local mods against Modrinth and lets the player pick updates with
 * real checkboxes. Every unverified mod is listed with a detailed reason
 * that can be opened from the «Причины» button.
 */
public class ModUpdatesScreen extends BaseScreen {

    private static final int ROW_HEIGHT = 22;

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
    private int pageSize = 1;
    private int pageCount = 1;
    private int listTop;
    private int listBottom;
    private int rowX;
    private int rowWidth;
    private Button updateButton;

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
        this.listTop = 56;
        this.listBottom = Math.max(this.listTop + ROW_HEIGHT, this.height - 68);
        this.pageSize = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        this.pageCount = Math.max(1, (this.entries.size() + this.pageSize - 1) / this.pageSize);
        if (this.page >= this.pageCount) {
            this.page = this.pageCount - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        this.rowWidth = Math.max(120, Math.min(430, this.width - 20));
        this.rowX = this.width / 2 - this.rowWidth / 2;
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
                error = message(exception);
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
                        } else if (this.failed.isEmpty()) {
                            this.status = "Обновлений не найдено";
                        } else {
                            this.status = "Обновлений не найдено • не проверено: "
                                + this.failed.size();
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
        this.failed.clear();
        if (scanned == null) {
            return;
        }
        this.result = scanned;
        for (AnalysisResult.UpdateInfo update : scanned.updates) {
            if (update == null) {
                continue;
            }
            String label = labelFor(scanned, update);
            if (update.error != null && !update.error.trim().isEmpty()) {
                addFailed(label + ": " + update.error.trim());
                continue;
            }
            if (update.downloadUrl == null || update.downloadUrl.trim().isEmpty()
                || update.sha512 == null || update.sha512.trim().isEmpty()
                || update.fileName == null || update.fileName.trim().isEmpty()) {
                addFailed(label + ": нет файла или SHA-512 на Modrinth");
                continue;
            }
            this.entries.add(new Entry(update, label));
        }
        for (AnalysisResult.ModInfo mod : scanned.mods) {
            if (mod != null && mod.error != null && !mod.error.trim().isEmpty()) {
                addFailed(displayName(mod) + ": ошибка чтения jar: " + mod.error.trim());
            }
        }
        for (AnalysisResult.Issue issue : scanned.issues) {
            if (issue == null || !"error".equalsIgnoreCase(issue.severity)) {
                continue;
            }
            String text = issue.message == null || issue.message.trim().isEmpty()
                ? issue.type : issue.message.trim();
            if (issue.file != null && !issue.file.trim().isEmpty()) {
                text += " (" + issue.file.trim() + ")";
            }
            addFailed(text);
        }
    }

    private void addFailed(String reason) {
        if (reason != null && !reason.trim().isEmpty() && !this.failed.contains(reason)) {
            this.failed.add(reason);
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
            return mod.name.trim();
        }
        if (mod.modId != null && !mod.modId.trim().isEmpty()) {
            return mod.modId.trim();
        }
        return mod.file == null ? "Мод" : mod.file;
    }

    private void buildList() {
        if (this.busy || this.entries.isEmpty()) {
            return;
        }
        int from = this.page * this.pageSize;
        int to = Math.min(this.entries.size(), from + this.pageSize);
        for (int i = from; i < to; i++) {
            final Entry entry = this.entries.get(i);
            String label = entry.label + ": " + text(entry.update.currentVersion)
                + " → " + text(entry.update.latestVersion);
            String fitted = UiText.fit(this.font, label, Math.max(24, this.rowWidth - 26));
            int y = this.listTop + (i - from) * ROW_HEIGHT;
            Checkbox checkbox = Checkbox.builder(UiText.literal(fitted), this.font)
                .pos(this.rowX, y)
                .maxWidth(this.rowWidth)
                .selected(entry.checked)
                .onValueChange((box, value) -> {
                    entry.checked = value;
                    refreshUpdateButton();
                })
                .build();
            this.addRenderableWidget(checkbox);
        }
    }

    private void buildBottom() {
        int row1 = this.height - 50;
        int reasonsCount = this.failed.size();
        String[] selectLabels = new String[] {
            "◀", "Все", "Снять",
            reasonsCount > 0 ? "Причины (" + reasonsCount + ")" : "Причины", "▶"
        };
        Runnable[] selectActions = new Runnable[] {
            () -> {
                if (this.page > 0) {
                    this.page--;
                    this.rebuild();
                }
            },
            () -> setAll(true),
            () -> setAll(false),
            () -> ScreenUtil.setScreen(new PagedTextScreen(this, "Непроверенные моды",
                this.failed)),
            () -> {
                if (this.page + 1 < this.pageCount) {
                    this.page++;
                    this.rebuild();
                }
            }
        };
        boolean[] selectEnabled = new boolean[] {
            this.page > 0,
            !this.busy && !this.entries.isEmpty(),
            !this.busy && selectedCount() > 0,
            !this.busy && !this.failed.isEmpty(),
            this.page + 1 < this.pageCount
        };
        layoutRow(row1, selectLabels, selectActions, selectEnabled);

        int bottom = this.height - 26;
        int selected = selectedCount();
        String[] bottomLabels = new String[] {
            "Назад", "Проверить снова",
            selected > 0 ? "Обновить (" + selected + ")" : "Обновить"
        };
        Runnable[] bottomActions = new Runnable[] {
            () -> ScreenUtil.setScreen(this.parent),
            () -> {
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
            },
            () -> confirmUpdate()
        };
        boolean[] bottomEnabled = new boolean[] {
            true,
            !this.busy,
            !this.busy && selected > 0
        };
        List<Button> buttons = layoutRow(bottom, bottomLabels, bottomActions, bottomEnabled);
        if (buttons.size() >= 3) {
            this.updateButton = buttons.get(2);
        }
    }

    private List<Button> layoutRow(int y, String[] labels, Runnable[] actions,
                                   boolean[] enabled) {
        int left = 8;
        int right = this.width - 8;
        int gap = 4;
        int count = labels.length;
        int available = Math.max(40, right - left);
        int usable = Math.max(count * 20, available - gap * (count - 1));
        int[] natural = new int[count];
        int sum = 0;
        for (int i = 0; i < count; i++) {
            natural[i] = Math.max(26, this.font.width(labels[i]) + 14);
            sum += natural[i];
        }
        int[] widths = new int[count];
        int used = 0;
        for (int i = 0; i < count; i++) {
            if (i == count - 1) {
                widths[i] = Math.max(20, usable - used);
            } else {
                widths[i] = Math.max(20, (int) ((long) usable * natural[i] / Math.max(1, sum)));
                used += widths[i];
            }
        }
        int total = 0;
        for (int width : widths) {
            total += width;
        }
        total += gap * (count - 1);
        int x = left + Math.max(0, (available - total) / 2);
        List<Button> buttons = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            final int index = i;
            int width = widths[i];
            Button button = Buttons.builder(
                    UiText.literal(UiText.fit(this.font, labels[i], Math.max(8, width - 6))),
                    b -> actions[index].run())
                .bounds(x, y, width, 20).build();
            button.active = enabled[i];
            this.addRenderableWidget(button);
            buttons.add(button);
            x += width + gap;
        }
        return buttons;
    }

    private void refreshUpdateButton() {
        if (this.updateButton == null) {
            return;
        }
        int selected = selectedCount();
        String label = selected > 0 ? "Обновить (" + selected + ")" : "Обновить";
        this.updateButton.setMessage(UiText.literal(
            UiText.fit(this.font, label, Math.max(8, this.updateButton.getWidth() - 6))));
        this.updateButton.active = !this.busy && selected > 0;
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
        message.add("После замены файлов игру нужно полностью закрыть и запустить снова.");
        AnalysisResult captured = this.result;
        ScreenUtil.setScreen(new ConfirmScreen(this, "Обновление модов", message,
            "Обновить", "Назад",
            () -> startUpdate(captured, chosen), () -> ScreenUtil.setScreen(this)));
    }

    private void startUpdate(AnalysisResult analysis, List<AnalysisResult.UpdateInfo> chosen) {
        PlatformHelper platform = PlatformHelper.getInstance();
        Screen returnScreen = new ModUpdatesScreen(this.parent, this.state);
        ScreenUtil.setScreen(new ProgressScreen(returnScreen, this.state, "Обновление модов",
            listener -> ModUpdater.apply(platform, this.state, analysis, chosen, listener)));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, "Обновления модов", this.width / 2, 12, 0xFFFFFF);
        String message = this.status;
        int color = 0xFFAAAAAA;
        if (message != null) {
            if (message.startsWith("Ошибка")) {
                color = 0xFF5555;
            } else if (!this.busy && this.entries.isEmpty() && this.failed.isEmpty()
                && message.startsWith("Обновлений не найдено")) {
                color = 0x55FF55;
            } else if (this.busy) {
                color = 0xFFFF55;
            }
            int y = 26;
            for (String line : UiText.wrap(this.font, message, maxWidth)) {
                if (y > 40) {
                    break;
                }
                graphics.centeredText(this.font, line, this.width / 2, y, color);
                y += 10;
            }
        }
        if (this.busy) {
            int barWidth = Math.min(220, this.width - 60);
            int x = this.width / 2 - barWidth / 2;
            int y = 62;
            int filled = barWidth / 3;
            if (this.progressTotal > 0) {
                filled = (int) Math.min(barWidth,
                    (long) barWidth * this.progressDone / this.progressTotal);
            }
            graphics.fill(x - 1, y - 1, x + barWidth + 1, y + 7, 0xFF000000);
            graphics.fill(x, y, x + barWidth, y + 6, 0xFF444444);
            graphics.fill(x, y, x + filled, y + 6, 0xFF55FF55);
            String hint = "Сканирование и запросы к Modrinth, это может занять несколько минут";
            for (String line : UiText.wrap(this.font, hint, maxWidth)) {
                if (y + 16 > this.height - 30) {
                    return;
                }
                graphics.centeredText(this.font, line, this.width / 2, y + 12, 0xFF777777);
                y += 10;
            }
            return;
        }
        if (!this.entries.isEmpty()) {
            String hint = "Отметьте моды галочками и нажмите «Обновить»";
            graphics.centeredText(this.font, UiText.fit(this.font, hint, maxWidth),
                this.width / 2, 42, 0xFFCC88);
            String info = "Выбрано: " + selectedCount() + " из " + this.entries.size()
                + (this.pageCount > 1
                    ? " • страница " + (this.page + 1) + " из " + this.pageCount : "")
                + (this.failed.isEmpty() ? "" : " • непроверенных: " + this.failed.size());
            graphics.centeredText(this.font, UiText.fit(this.font, info, maxWidth),
                this.width / 2, this.height - 66, 0xFFAAAAAA);
        } else if (!this.failed.isEmpty()) {
            String hint = "Не проверено модов: " + this.failed.size()
                + ". Подробные причины откройте кнопкой «Причины».";
            int y = 52;
            for (String line : UiText.wrap(this.font, hint, maxWidth)) {
                if (y > this.height - 70) {
                    return;
                }
                graphics.centeredText(this.font, line, this.width / 2, y, 0xFFCC77);
                y += 10;
            }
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

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
    }
}
