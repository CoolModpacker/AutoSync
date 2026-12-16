package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModInstallService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Modrinth search and installation screen. The query and filters are shown at
 * the top, results support multiple selection and local paging. Installation
 * always targets the current instance and resolves required dependencies
 * before writing any file.
 */
public class ModSearchScreen extends BaseScreen {

    private static final String[] LOADERS = {"NeoForge", "Fabric", "Forge", "Любой"};
    private static final String[] LOADER_VALUES = {"NeoForge", "Fabric", "Forge", "any"};
    private static final String[] SIDES = {"Любая", "Клиент", "Сервер", "Обе"};
    private static final String[] SIDE_VALUES = {"any", "client", "server", "both"};
    private static final String[] SORTS = {"Точность", "Загрузки", "Подписки", "Новые", "Обновлено"};
    private static final String[] SORT_VALUES = {"relevance", "downloads", "follows", "newest", "updated"};
    private static final int LIMIT = 50;

    private static final class Entry {
        final ModrinthClient.Hit hit;
        boolean checked;

        Entry(ModrinthClient.Hit hit) {
            this.hit = hit;
        }
    }

    private final Screen parent;
    private final State state;
    private final List<Entry> entries = new ArrayList<>();
    private EditBox queryBox;
    private EditBox versionBox;
    private String query = "";
    private String version;
    private String loader;
    private String side = "any";
    private String sort = "relevance";
    private volatile String status = "Введите запрос и нажмите «Найти»";
    private volatile long progressDone;
    private volatile long progressTotal = -1;
    private int totalHits;
    private boolean busy;
    private boolean searchStarted;
    private volatile Thread searchThread;
    private int generation;
    private int page;

    public ModSearchScreen(Screen parent, State state) {
        super(UiText.literal("Поиск модов"));
        this.parent = parent;
        this.state = state;
        PlatformHelper platform = PlatformHelper.getInstance();
        this.loader = platform == null ? "NeoForge" : platform.getPlatformName();
        this.version = platform == null ? "" : platform.getMinecraftVersion();
        if (this.version == null) {
            this.version = "";
        }
    }

    @Override
    protected void init() {
        int gap = 4;
        int total = Math.min(440, this.width - 30);
        int left = this.width / 2 - total / 2;

        int searchWidth = Math.min(90, total / 4);
        this.queryBox = new EditBox(this.font, left, 28, total - searchWidth - gap, 20,
            UiText.literal("Запрос"));
        this.queryBox.setMaxLength(120);
        this.queryBox.setValue(this.query);
        EditBoxes.hint(this.queryBox, UiText.literal("Название мода, например modernfix"));
        this.addRenderableWidget(this.queryBox);
        addRenderableWidget(Buttons.builder(UiText.literal("Найти"), button -> {
            captureFields();
            startSearch();
        }).bounds(left + total - searchWidth, 28, searchWidth, 20).build());

        int versionWidth = Math.min(90, total / 4);
        int filterWidth = (total - versionWidth - gap * 3) / 3;
        this.versionBox = new EditBox(this.font, left, 52, versionWidth, 20,
            UiText.literal("Версия"));
        this.versionBox.setMaxLength(30);
        this.versionBox.setValue(this.version);
        EditBoxes.hint(this.versionBox, UiText.literal("Версия, пусто = любая"));
        this.addRenderableWidget(this.versionBox);
        int filterLeft = left + versionWidth + gap;
        addRenderableWidget(Buttons.builder(UiText.literal(UiText.shortText(
                "Загрузчик: " + displayLoader(), Math.max(8, filterWidth / 6 - 2))),
            button -> cycleLoader()).bounds(filterLeft, 52, filterWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(UiText.shortText(
                "Сторона: " + displaySide(), Math.max(8, filterWidth / 6 - 2))),
            button -> cycleSide()).bounds(filterLeft + filterWidth + gap, 52, filterWidth, 20)
            .build());
        addRenderableWidget(Buttons.builder(UiText.literal(UiText.shortText(
                "Сортировка: " + displaySort(), Math.max(8, filterWidth / 6 - 2))),
            button -> cycleSort()).bounds(filterLeft + (filterWidth + gap) * 2, 52,
            filterWidth, 20).build());

        buildResults();
        buildBottom();
        if (!this.searchStarted && !this.busy) {
            startSearch();
        }
    }

    private void captureFields() {
        if (this.queryBox != null) {
            this.query = this.queryBox.getValue();
        }
        if (this.versionBox != null) {
            this.version = this.versionBox.getValue();
        }
    }

    private void buildResults() {
        if (this.entries.isEmpty()) {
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
        int width = Math.min(440, this.width - 30);
        int left = this.width / 2 - width / 2;
        for (int i = from; i < to; i++) {
            Entry entry = this.entries.get(i);
            addRenderableWidget(Buttons.builder(UiText.literal(rowLabel(entry, width)),
                button -> {
                    entry.checked = !entry.checked;
                    this.rebuild();
                }).bounds(left, 84 + (i - from) * 22, width, 20).build());
        }
    }

    private void buildBottom() {
        int gap = 4;
        int row1 = this.height - 52;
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
        none.active = !this.busy && selectedCount() > 0;
        addRenderableWidget(none);
        Button next = Buttons.builder(UiText.literal("▶"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(left4 + (width4 + gap) * 3, row1, width4, 20).build();
        next.active = this.page + 1 < pageCount();
        addRenderableWidget(next);

        int width3 = Math.min(170, (this.width - 30 - gap * 2) / 3);
        int left3 = this.width / 2 - (width3 * 3 + gap * 2) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left3, this.height - 28, width3, 20).build());
        int selected = selectedCount();
        Button install = Buttons.builder(UiText.literal(selected > 0
            ? "Установить (" + selected + ")" : "Установить"), button -> confirmInstall())
            .bounds(left3 + width3 + gap, this.height - 28, width3, 20).build();
        install.active = !this.busy && selected > 0;
        addRenderableWidget(install);
        addRenderableWidget(Buttons.builder(UiText.literal("Сброс"), button -> resetFilters())
            .bounds(left3 + (width3 + gap) * 2, this.height - 28, width3, 20).build());
    }

    private void startSearch() {
        if (this.busy) {
            return;
        }
        this.busy = true;
        this.searchStarted = true;
        this.entries.clear();
        this.page = 0;
        this.totalHits = 0;
        this.progressDone = 0;
        this.progressTotal = -1;
        this.status = "Поиск на Modrinth...";
        int myGeneration = ++this.generation;
        String requestedQuery = this.query == null ? "" : this.query.trim();
        String requestedLoader = loaderValue();
        String requestedVersion = this.version == null ? "" : this.version.trim();
        String requestedSide = this.side;
        String requestedSort = this.sort;
        Thread thread = new Thread(() -> {
            ModrinthClient.SearchResult found = null;
            String error = null;
            try {
                found = ModrinthClient.search(requestedQuery, requestedLoader,
                    requestedVersion, requestedSide, requestedSort, LIMIT, 0);
            } catch (Exception exception) {
                error = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            }
            ModrinthClient.SearchResult finalFound = found;
            String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка поиска: " + finalError;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                        return;
                    }
                    fillEntries(finalFound);
                    if (this.entries.isEmpty()) {
                        this.status = requestedQuery.isEmpty()
                            ? "Ничего не найдено для выбранных фильтров"
                            : "Ничего не найдено по запросу «" + requestedQuery + "»";
                    } else {
                        this.status = "Найдено: " + this.totalHits
                            + " • показано: " + this.entries.size();
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-mod-search");
        thread.setDaemon(true);
        this.searchThread = thread;
        thread.start();
    }

    private void fillEntries(ModrinthClient.SearchResult found) {
        if (found == null) {
            return;
        }
        this.totalHits = found.total;
        for (ModrinthClient.Hit hit : found.hits) {
            if (hit == null || hit.projectId == null || hit.projectId.trim().isEmpty()) {
                continue;
            }
            this.entries.add(new Entry(hit));
        }
    }

    private void cycleLoader() {
        if (this.busy) {
            return;
        }
        captureFields();
        this.loader = LOADERS[(indexOf(LOADERS, this.loader) + 1) % LOADERS.length];
        startSearch();
    }

    private void cycleSide() {
        if (this.busy) {
            return;
        }
        captureFields();
        int current = indexOf(SIDE_VALUES, this.side);
        this.side = SIDE_VALUES[(current + 1) % SIDE_VALUES.length];
        startSearch();
    }

    private void cycleSort() {
        if (this.busy) {
            return;
        }
        captureFields();
        int current = indexOf(SORT_VALUES, this.sort);
        this.sort = SORT_VALUES[(current + 1) % SORT_VALUES.length];
        startSearch();
    }

    private void resetFilters() {
        if (this.busy) {
            return;
        }
        PlatformHelper platform = PlatformHelper.getInstance();
        this.query = "";
        this.loader = platform == null ? "NeoForge" : platform.getPlatformName();
        this.version = platform == null || platform.getMinecraftVersion() == null
            ? "" : platform.getMinecraftVersion();
        this.side = "any";
        this.sort = "relevance";
        this.queryBox = null;
        this.versionBox = null;
        this.page = 0;
        startSearch();
        this.rebuild();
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

    private void confirmInstall() {
        List<ModrinthClient.Hit> chosen = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        for (Entry entry : this.entries) {
            if (!entry.checked) {
                continue;
            }
            chosen.add(entry.hit);
            if (lines.size() < 8) {
                lines.add(text(entry.hit.title) + " | " + text(entry.hit.author));
            }
        }
        if (chosen.isEmpty()) {
            return;
        }
        List<String> message = new ArrayList<>();
        message.add("Выбрано модов: " + chosen.size());
        message.addAll(lines);
        if (chosen.size() > lines.size()) {
            message.add("и ещё " + (chosen.size() - lines.size()));
        }
        message.add("Обязательные зависимости будут добавлены автоматически.");
        message.add("Опциональные зависимости не устанавливаются.");
        message.add("Установка идёт в текущий инстанс, старые jar сохраняются в autosync/backups.");
        message.add("После установки игру нужно перезапустить.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Установка модов", message, "Установить",
            "Назад", () -> startInstall(chosen), () -> ScreenUtil.setScreen(this)));
    }

    private void startInstall(List<ModrinthClient.Hit> chosen) {
        PlatformHelper platform = PlatformHelper.getInstance();
        Screen returnScreen = new ModSearchScreen(this.parent, this.state);
        ScreenUtil.setScreen(new ProgressScreen(returnScreen, this.state, "Установка модов",
            listener -> ModInstallService.install(platform, this.state, chosen, listener)));
    }

    private int pageSize() {
        return Math.max(1, (this.height - 84 - 74) / 22);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.entries.size() + size - 1) / size);
    }

    private String rowLabel(Entry entry, int width) {
        StringBuilder text = new StringBuilder();
        text.append(entry.checked ? "[x] " : "[ ] ");
        text.append(text(entry.hit.title));
        if (entry.hit.downloads > 0) {
            text.append(" | ").append(downloads(entry.hit.downloads));
        }
        if (entry.hit.author != null && !entry.hit.author.trim().isEmpty()) {
            text.append(" | ").append(entry.hit.author);
        }
        return UiText.shortText(text.toString(), Math.max(20, width / 6 - 4));
    }

    private String displayLoader() {
        int index = indexOf(LOADERS, this.loader);
        if (index < 0) {
            return this.loader == null || this.loader.trim().isEmpty() ? "Любой" : this.loader;
        }
        return LOADERS[index];
    }

    private String loaderValue() {
        int index = indexOf(LOADERS, this.loader);
        return index < 0 ? (this.loader == null ? "any" : this.loader) : LOADER_VALUES[index];
    }

    private String displaySide() {
        int index = Math.max(0, indexOf(SIDE_VALUES, this.side));
        return SIDES[index];
    }

    private String displaySort() {
        int index = Math.max(0, indexOf(SORT_VALUES, this.sort));
        return SORTS[index];
    }

    private static int indexOf(String[] values, String value) {
        if (value == null) {
            return -1;
        }
        for (int i = 0; i < values.length; i++) {
            if (values[i].equalsIgnoreCase(value)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Поиск модов на Modrinth", this.width / 2, 12, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        int color = 0xFFAAAAAA;
        String message = this.status;
        if (message != null && message.startsWith("Ошибка")) {
            color = 0xFF5555;
        } else if (!this.busy && !this.entries.isEmpty()) {
            color = 0xFFCC88;
        }
        if (message != null) {
            graphics.centeredText(this.font, UiText.shortText(message, maxChars),
                this.width / 2, 76, color);
        }
        if (this.busy) {
            int barWidth = Math.min(220, this.width - 60);
            int x = this.width / 2 - barWidth / 2;
            int y = 120;
            graphics.fill(x - 1, y - 1, x + barWidth + 1, y + 7, 0xFF000000);
            graphics.fill(x, y, x + barWidth, y + 6, 0xFF444444);
            graphics.fill(x, y, x + barWidth / 3, y + 6, 0xFF55FF55);
            graphics.centeredText(this.font, "Запрос к Modrinth...", this.width / 2, y + 16,
                0xFF777777);
            return;
        }
        if (this.entries.isEmpty()) {
            graphics.centeredText(this.font,
                UiText.shortText("Измените запрос или фильтры и нажмите «Найти»", maxChars),
                this.width / 2, 116, 0xFF777777);
            return;
        }
        int pages = pageCount();
        String info = "Выбрано: " + selectedCount() + " из " + this.entries.size()
            + (pages > 1 ? " • Страница " + (this.page + 1) + " из " + pages : "");
        graphics.centeredText(this.font, UiText.shortText(info, maxChars),
            this.width / 2, this.height - 66, 0xFFAAAAAA);
    }

    private static String downloads(long value) {
        if (value >= 1000000L) {
            return String.format(Locale.ROOT, "%.1f млн", value / 1000000.0);
        }
        if (value >= 1000L) {
            return String.format(Locale.ROOT, "%.1f тыс.", value / 1000.0);
        }
        return Long.toString(value);
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "без названия" : value;
    }

    @Override
    public void onClose() {
        this.generation++;
        Thread thread = this.searchThread;
        if (thread != null) {
            thread.interrupt();
        }
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
