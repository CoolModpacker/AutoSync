package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.analyze.AnalysisHistory;
import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.Analyzer;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lists analysis snapshots from autosync/history and compares two of them.
 * UPD may create a new snapshot; the AM screen opens the history read-only.
 */
public class AnalysisHistoryScreen extends BaseScreen {

    private static final class Entry {
        final AnalysisHistory.Snapshot snapshot;
        boolean checked;

        Entry(AnalysisHistory.Snapshot snapshot) {
            this.snapshot = snapshot;
        }
    }

    private final Screen parent;
    private final State state;
    private final boolean readOnly;
    private final List<Entry> entries = new ArrayList<>();
    private volatile String status = "Чтение истории...";
    private volatile boolean busy;
    private boolean started;
    private volatile Thread worker;
    private int generation;
    private int page;

    public AnalysisHistoryScreen(Screen parent, State state, boolean readOnly) {
        super(UiText.literal("История анализа"));
        this.parent = parent;
        this.state = state;
        this.readOnly = readOnly;
    }

    @Override
    protected void init() {
        buildList();
        buildButtons();
        if (!this.started && !this.busy) {
            startLoad();
        }
    }

    private void startLoad() {
        if (this.busy) {
            return;
        }
        this.started = true;
        this.busy = true;
        this.status = "Чтение истории...";
        final int myGeneration = ++this.generation;
        final Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            List<AnalysisHistory.Snapshot> snapshots = null;
            String error = null;
            try {
                snapshots = AnalysisHistory.list(gameDir);
            } catch (Exception exception) {
                error = message(exception);
            }
            List<AnalysisHistory.Snapshot> finalSnapshots = snapshots;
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
                    } else {
                        replaceEntries(finalSnapshots);
                        this.status = this.entries.isEmpty()
                            ? "История пуста" : "Снимков: " + this.entries.size();
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-history-list");
        thread.setDaemon(true);
        this.worker = thread;
        thread.start();
    }

    private void replaceEntries(List<AnalysisHistory.Snapshot> snapshots) {
        Set<String> checked = new HashSet<>();
        for (Entry entry : this.entries) {
            if (entry.checked) {
                checked.add(entry.snapshot.name);
            }
        }
        this.entries.clear();
        if (snapshots == null) {
            return;
        }
        for (AnalysisHistory.Snapshot snapshot : snapshots) {
            Entry entry = new Entry(snapshot);
            entry.checked = checked.contains(snapshot.name);
            this.entries.add(entry);
        }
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
        int width = Math.min(440, this.width - 40);
        int x = this.width / 2 - width / 2;
        int from = this.page * pageSize;
        int to = Math.min(this.entries.size(), from + pageSize);
        int maxChars = Math.max(20, width / 6 - 4);
        for (int i = from; i < to; i++) {
            Entry entry = this.entries.get(i);
            String label = (entry.checked ? "[x] " : "[ ] ") + rowText(entry.snapshot);
            addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.shortText(label, maxChars)), button -> toggle(entry))
                .bounds(x, 70 + (i - from) * 22, width, 20).build());
        }
    }

    private void buildButtons() {
        int gap = 4;
        int bottom = this.height - 28;
        int columns = this.readOnly ? 3 : 4;
        int width = Math.min(140, (this.width - 30 - gap * (columns - 1)) / columns);
        int left = this.width / 2 - (width * columns + gap * (columns - 1)) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, bottom, width, 20).build());
        int index = 1;
        if (!this.readOnly) {
            Button create = Buttons.builder(UiText.literal("Снимок"), button -> createSnapshot())
                .tooltip(UiText.literal("Просканировать mods и сохранить снимок в autosync/history"))
                .bounds(left + (width + gap) * index, bottom, width, 20).build();
            create.active = !this.busy;
            addRenderableWidget(create);
            index++;
        }
        int selected = selectedCount();
        Button compare = Buttons.builder(UiText.literal(selected > 0
            ? "Сравнить (" + selected + ")" : "Сравнить"), button -> compare())
            .tooltip(UiText.literal("Отметьте два снимка для сравнения"))
            .bounds(left + (width + gap) * index, bottom, width, 20).build();
        compare.active = !this.busy && selected == 2;
        addRenderableWidget(compare);
        index++;
        Button refresh = Buttons.builder(UiText.literal("Обновить"), button -> {
            this.started = false;
            this.busy = false;
            this.entries.clear();
            this.page = 0;
            this.rebuild();
        }).bounds(left + (width + gap) * index, bottom, width, 20).build();
        refresh.active = !this.busy;
        addRenderableWidget(refresh);

        int navY = bottom - 24;
        int navWidth = Math.min(120, (this.width - 30 - gap) / 2);
        int navLeft = this.width / 2 - navWidth - gap / 2;
        Button previous = Buttons.builder(UiText.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(navLeft, navY, navWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(UiText.literal("Ещё"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(navLeft + navWidth + gap, navY, navWidth, 20).build();
        next.active = this.page + 1 < pageCount();
        addRenderableWidget(next);
    }

    private void toggle(Entry entry) {
        if (entry.checked) {
            entry.checked = false;
        } else if (selectedCount() >= 2) {
            this.status = "Можно выбрать не больше двух снимков";
        } else {
            entry.checked = true;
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

    private void createSnapshot() {
        if (this.readOnly || this.busy) {
            return;
        }
        this.busy = true;
        this.status = "Сканирование mods для снимка...";
        final int myGeneration = ++this.generation;
        final Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            AnalysisHistory.Snapshot saved = null;
            List<AnalysisHistory.Snapshot> snapshots = null;
            String error = null;
            try {
                AnalysisResult result = Analyzer.scan(gameDir, (text, done, total) ->
                    AnalysisHistoryScreen.this.status = text);
                saved = AnalysisHistory.save(gameDir, result);
                snapshots = AnalysisHistory.list(gameDir);
            } catch (Exception exception) {
                error = message(exception);
            }
            AnalysisHistory.Snapshot finalSaved = saved;
            List<AnalysisHistory.Snapshot> finalSnapshots = snapshots;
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
                    } else {
                        replaceEntries(finalSnapshots);
                        this.status = "Снимок сохранён: " + finalSaved.time;
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-history-save");
        thread.setDaemon(true);
        this.worker = thread;
        thread.start();
    }

    private void compare() {
        if (this.busy) {
            return;
        }
        List<Entry> chosen = new ArrayList<>();
        for (Entry entry : this.entries) {
            if (entry.checked) {
                chosen.add(entry);
            }
        }
        if (chosen.size() != 2) {
            this.status = "Выберите два снимка";
            this.rebuild();
            return;
        }
        Entry first = chosen.get(0);
        Entry second = chosen.get(1);
        if (!first.snapshot.valid) {
            this.status = "Снимок повреждён: " + first.snapshot.name;
            this.rebuild();
            return;
        }
        if (!second.snapshot.valid) {
            this.status = "Снимок повреждён: " + second.snapshot.name;
            this.rebuild();
            return;
        }
        Entry older = first.snapshot.sortTime <= second.snapshot.sortTime ? first : second;
        Entry newer = older == first ? second : first;
        this.busy = true;
        this.status = "Сравнение снимков...";
        final int myGeneration = ++this.generation;
        final Path olderPath = older.snapshot.path;
        final Path newerPath = newer.snapshot.path;
        final String olderLabel = older.snapshot.displayName();
        final String newerLabel = newer.snapshot.displayName();
        Thread thread = new Thread(() -> {
            AnalysisHistory.Comparison comparison = null;
            String error = null;
            try {
                AnalysisResult oldResult = AnalysisHistory.load(olderPath);
                AnalysisResult newResult = AnalysisHistory.load(newerPath);
                comparison = AnalysisHistory.compare(oldResult, newResult);
            } catch (Exception exception) {
                error = message(exception);
            }
            AnalysisHistory.Comparison finalComparison = comparison;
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
                        this.rebuild();
                    } else {
                        ScreenUtil.setScreen(new AnalysisCompareScreen(this,
                            olderLabel, newerLabel, finalComparison));
                    }
                });
            }
        }, "AutoSync-history-compare");
        thread.setDaemon(true);
        this.worker = thread;
        thread.start();
    }

    private int pageSize() {
        return Math.max(1, (this.height - 166) / 22);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.entries.size() + size - 1) / size);
    }

    private static String rowText(AnalysisHistory.Snapshot snapshot) {
        if (!snapshot.valid) {
            return snapshot.time + " | повреждён";
        }
        return snapshot.time + " | модов: " + snapshot.mods
            + " | проблем: " + snapshot.issues;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "История анализа", this.width / 2, 14, 0xFFFFFF);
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
        String hint = this.readOnly
            ? "Только чтение: снимки создаются в UPD"
            : "Снимки хранятся в autosync/history. Отметьте два для сравнения.";
        graphics.centeredText(this.font, UiText.shortText(hint, maxChars),
            this.width / 2, 50, 0xFFCC88);
        if (this.entries.isEmpty()) {
            graphics.centeredText(this.font,
                this.readOnly ? "Снимков пока нет" : "Создайте первый снимок кнопкой «Снимок»",
                this.width / 2, 86, 0xFF777777);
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
}
