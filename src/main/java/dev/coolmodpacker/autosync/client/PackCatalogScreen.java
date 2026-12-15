package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackIndex;
import dev.coolmodpacker.autosync.core.PackInfo;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.Version;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class PackCatalogScreen extends BaseScreen {

    private static final int LIST_TOP = 86;
    private static final int PACK_HEIGHT = 52;
    private static final int HEADER_HEIGHT = 18;

    private static final class CatalogRow {
        final String author;
        final PackInfo pack;

        CatalogRow(String author, PackInfo pack) {
            this.author = author;
            this.pack = pack;
        }

        boolean isHeader() {
            return this.pack == null;
        }
    }

    private final Screen parent;
    private final State state;
    private final List<PackInfo> all = new ArrayList<>();
    private final List<String> authors = new ArrayList<>();
    private final List<String> minecraftVersions = new ArrayList<>();
    private final Set<String> loaders = new LinkedHashSet<>();
    private boolean loading;
    private boolean loaded;
    private String status;
    private String authorFilter;
    private String loaderFilter;
    private String minecraftFilter;
    private String sortMode = "обновление";
    private boolean compatibleOnly;
    private int page;

    public PackCatalogScreen(Screen parent, State state) {
        super(UiText.literal("Каталог сборок"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        if (!this.loaded && !this.loading) {
            loadAsync();
        }
        buildFilters();
        buildList();
        buildBottom();
    }

    private void buildFilters() {
        int gap = 4;
        int width = Math.max(90, (this.width - 40 - gap * 2) / 3);
        int left = this.width / 2 - (width * 3 + gap * 2) / 2;
        int y = 30;
        addRenderableWidget(Buttons.builder(UiText.literal("Автор: " + shortLabel(this.authorFilter)),
            button -> {
                this.authorFilter = cycle(this.authorFilter, authorOptions());
                this.page = 0;
                this.rebuild();
            }).bounds(left, y, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Загрузчик: " + shortLabel(this.loaderFilter)),
            button -> {
                this.loaderFilter = cycle(this.loaderFilter, loaderOptions());
                this.page = 0;
                this.rebuild();
            }).bounds(left + width + gap, y, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Игра: " + shortLabel(this.minecraftFilter)),
            button -> {
                this.minecraftFilter = cycle(this.minecraftFilter, minecraftOptions());
                this.page = 0;
                this.rebuild();
            }).bounds(left + (width + gap) * 2, y, width, 20).build());

        int secondWidth = Math.max(110, (this.width - 40 - gap) / 2);
        int secondLeft = this.width / 2 - (secondWidth * 2 + gap) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Сортировка: " + this.sortMode), button -> {
            this.sortMode = nextSort(this.sortMode);
            this.page = 0;
            this.rebuild();
        }).bounds(secondLeft, y + 24, secondWidth, 20).build());
        Button compatible = Buttons.builder(UiText.literal(this.compatibleOnly
            ? "Только совместимые" : "Все версии игры"), button -> {
            this.compatibleOnly = !this.compatibleOnly;
            this.page = 0;
            this.rebuild();
        }).bounds(secondLeft + secondWidth + gap, y + 24, secondWidth, 20).build();
        addRenderableWidget(compatible);
    }

    private void buildList() {
        if (this.loading) {
            return;
        }
        List<CatalogRow> rows = currentPages().get(this.page);
        int cardWidth = Math.min(430, this.width - 48);
        int x = this.width / 2 - cardWidth / 2;
        int y = LIST_TOP;
        for (CatalogRow row : rows) {
            if (row.isHeader()) {
                y += HEADER_HEIGHT;
                continue;
            }
            PackInfo pack = row.pack;
            String label = UiText.shortText(pack.displayName()
                + (pack.version == null ? "" : "  " + pack.version), 48);
            addRenderableWidget(Buttons.builder(UiText.literal(label), button -> open(pack))
                .bounds(x + 22, y, cardWidth - 22, 20).build());
            y += PACK_HEIGHT;
        }
    }

    private void buildBottom() {
        int y = this.height - 28;
        int gap = 4;
        int width = Math.min(150, (this.width - 30) / 3);
        int total = width * 3 + gap * 2;
        int left = this.width / 2 - total / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, y, width, 20).build());
        int pages = currentPages().size();
        Button previous = Buttons.builder(UiText.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(left + width + gap, y, width, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(UiText.literal("Ещё"), button -> {
            if (this.page + 1 < pages().size()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(left + (width + gap) * 2, y, width, 20).build();
        next.active = this.page + 1 < pages;
        addRenderableWidget(next);
    }

    private void open(PackInfo pack) {
        ScreenUtil.setScreen(new PackDetailsScreen(this, this.state, pack));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Каталог сборок", this.width / 2, 14, 0xFFFFFF);
        List<PackInfo> visible = visiblePacks();
        List<List<CatalogRow>> pages = currentPages();
        if (this.status != null) {
            graphics.centeredText(this.font, UiText.shortText(this.status, 68),
                this.width / 2, 72, 0xFFFF55);
        } else if (this.loaded && visible.isEmpty()) {
            graphics.centeredText(this.font, "Нет сборок по выбранным фильтрам",
                this.width / 2, 72, 0xAAAAAA);
        }
        int cardWidth = Math.min(430, this.width - 48);
        int x = this.width / 2 - cardWidth / 2;
        int y = LIST_TOP;
        for (CatalogRow row : pages.get(this.page)) {
            if (row.isHeader()) {
                String heading = "От автора: " + row.author;
                graphics.text(this.font, UiText.shortText(heading, 48), x, y, 0xFFFFD27F, false);
                y += HEADER_HEIGHT;
                continue;
            }
            PackInfo pack = row.pack;
            Object icon = PackIcons.get(pack.iconUrl());
            if (icon != null) {
                graphics.image(icon, x, y + 2, 16, 16);
            } else {
                graphics.fill(x, y + 2, x + 16, y + 18, 0xFF2A2F3A);
                String letter = pack.displayName().isEmpty() ? "?"
                    : pack.displayName().substring(0, 1).toUpperCase(Locale.ROOT);
                graphics.centeredText(this.font, letter, x + 8, y + 6, 0xFFCCCCCC);
            }
            String meta = metaLine(pack);
            graphics.text(this.font, UiText.shortText(meta, 62), x + 22, y + 21, 0xFF9AA4B2, false);
            String description = pack.description == null ? "" : pack.description;
            graphics.text(this.font, UiText.shortText(description, 66), x + 22, y + 32, 0xFF777777, false);
            y += PACK_HEIGHT;
        }
        if (pages.size() > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages.size(),
                this.width / 2, this.height - 42, 0xFFAAAAAA);
        }
    }

    private String metaLine(PackInfo pack) {
        StringBuilder builder = new StringBuilder();
        builder.append(pack.authorName());
        if (pack.loaders != null && !pack.loaders.isEmpty()) {
            builder.append(" • ").append(String.join("/", pack.loaders));
        }
        if (pack.minecraft != null && !pack.minecraft.isEmpty()) {
            builder.append(" • MC ").append(String.join(", ", pack.minecraft));
        }
        if (pack.updatedAt != null && !pack.updatedAt.trim().isEmpty()) {
            builder.append(" • ").append(pack.updatedAt.length() >= 10
                ? pack.updatedAt.substring(0, 10) : pack.updatedAt);
        }
        return builder.toString();
    }

    private List<PackInfo> visiblePacks() {
        List<PackInfo> result = new ArrayList<>();
        String currentMc = currentMinecraft();
        String currentLoader = currentLoader();
        for (PackInfo pack : this.all) {
            if (this.authorFilter != null && !this.authorFilter.equals(pack.authorName())) {
                continue;
            }
            if (this.loaderFilter != null && !containsIgnoreCase(pack.loaders, this.loaderFilter)) {
                continue;
            }
            if (this.minecraftFilter != null && !containsIgnoreCase(pack.minecraft, this.minecraftFilter)) {
                continue;
            }
            if (this.compatibleOnly) {
                if (currentMc != null && pack.minecraft != null && !pack.minecraft.isEmpty()
                    && !containsIgnoreCase(pack.minecraft, currentMc)) {
                    continue;
                }
                if (currentLoader != null && pack.loaders != null && !pack.loaders.isEmpty()
                    && !containsIgnoreCase(pack.loaders, currentLoader)) {
                    continue;
                }
            }
            result.add(pack);
        }
        Comparator<PackInfo> comparator;
        switch (this.sortMode) {
            case "название":
                comparator = Comparator.comparing(PackInfo::displayName, String.CASE_INSENSITIVE_ORDER);
                break;
            case "автор":
                comparator = Comparator.comparing(PackInfo::authorName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(PackInfo::displayName, String.CASE_INSENSITIVE_ORDER);
                break;
            case "версия":
                comparator = (first, second) -> compareVersion(second.version, first.version);
                break;
            case "игра":
                comparator = (first, second) -> compareVersion(last(second.minecraft), last(first.minecraft));
                break;
            default:
                comparator = (first, second) -> compareVersion(second.updatedAt, first.updatedAt);
                break;
        }
        result.sort(comparator);
        return result;
    }

    private List<String> authorOptions() {
        List<String> result = new ArrayList<>();
        result.add(null);
        result.addAll(this.authors);
        return result;
    }

    private List<String> loaderOptions() {
        List<String> result = new ArrayList<>();
        result.add(null);
        for (String loader : this.loaders) {
            result.add(loader);
        }
        return result;
    }

    private List<String> minecraftOptions() {
        List<String> result = new ArrayList<>();
        result.add(null);
        result.addAll(this.minecraftVersions);
        return result;
    }

    private List<List<CatalogRow>> currentPages() {
        List<List<CatalogRow>> pages = pages();
        if (this.page >= pages.size()) {
            this.page = pages.size() - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        return pages;
    }

    private List<List<CatalogRow>> pages() {
        List<CatalogRow> rows = catalogRows(visiblePacks());
        List<List<CatalogRow>> pages = new ArrayList<>();
        int available = Math.max(HEADER_HEIGHT + PACK_HEIGHT, this.height - LIST_TOP - 46);
        List<CatalogRow> current = new ArrayList<>();
        int used = 0;
        for (int i = 0; i < rows.size(); i++) {
            CatalogRow row = rows.get(i);
            int rowHeight = row.isHeader() ? HEADER_HEIGHT : PACK_HEIGHT;
            int needed = rowHeight;
            if (row.isHeader() && i + 1 < rows.size() && !rows.get(i + 1).isHeader()) {
                needed += PACK_HEIGHT;
            }
            if (!current.isEmpty() && used + needed > available) {
                pages.add(current);
                current = new ArrayList<>();
                used = 0;
            }
            current.add(row);
            used += rowHeight;
        }
        if (!current.isEmpty()) {
            pages.add(current);
        }
        if (pages.isEmpty()) {
            pages.add(new ArrayList<CatalogRow>());
        }
        return pages;
    }

    private List<CatalogRow> catalogRows(List<PackInfo> visible) {
        List<CatalogRow> rows = new ArrayList<>();
        boolean grouped = "автор".equals(this.sortMode) || this.authorFilter != null;
        String lastAuthor = null;
        for (PackInfo pack : visible) {
            if (grouped) {
                String author = pack.authorName();
                if (lastAuthor == null || !lastAuthor.equalsIgnoreCase(author)) {
                    rows.add(new CatalogRow(author, null));
                    lastAuthor = author;
                }
            }
            rows.add(new CatalogRow(null, pack));
        }
        return rows;
    }

    private void loadAsync() {
        this.loading = true;
        this.status = "Загрузка каталога...";
        Thread thread = new Thread(() -> {
            try {
                PackIndex index = PackService.fetchIndex();
                List<PackInfo> found = new ArrayList<>();
                Set<String> authorSet = new LinkedHashSet<>();
                Set<String> mcSet = new LinkedHashSet<>();
                Set<String> loaderSet = new LinkedHashSet<>();
                for (PackInfo pack : index.packs) {
                    if (pack == null || !pack.isValid()) {
                        continue;
                    }
                    found.add(pack);
                    authorSet.add(pack.authorName());
                    if (pack.minecraft != null) {
                        mcSet.addAll(pack.minecraft);
                    }
                    if (pack.loaders != null) {
                        loaderSet.addAll(pack.loaders);
                    }
                }
                List<String> mc = new ArrayList<>(mcSet);
                mc.sort((first, second) -> compareVersion(second, first));
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.all.clear();
                        this.all.addAll(found);
                        this.authors.clear();
                        this.authors.addAll(authorSet);
                        this.minecraftVersions.clear();
                        this.minecraftVersions.addAll(mc);
                        this.loaders.clear();
                        this.loaders.addAll(loaderSet);
                        this.loading = false;
                        this.loaded = true;
                        this.status = found.isEmpty() ? "В каталоге пока нет сборок" : null;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            } catch (Exception exception) {
                String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.loading = false;
                        this.loaded = true;
                        this.status = "Ошибка каталога: " + message;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            }
        }, "AutoSync-catalog");
        thread.setDaemon(true);
        thread.start();
    }

    private static String currentMinecraft() {
        try {
            return dev.coolmodpacker.autosync.platform.PlatformHelper.getInstance().getMinecraftVersion();
        } catch (Exception exception) {
            return null;
        }
    }

    private static String currentLoader() {
        try {
            return dev.coolmodpacker.autosync.platform.PlatformHelper.getInstance().getPlatformName();
        } catch (Exception exception) {
            return null;
        }
    }

    private static boolean containsIgnoreCase(List<String> values, String value) {
        if (values == null || value == null) {
            return false;
        }
        for (String entry : values) {
            if (entry != null && entry.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    private static String last(List<String> values) {
        return values == null || values.isEmpty() ? null : values.get(values.size() - 1);
    }

    private static int compareVersion(String first, String second) {
        if (first == null && second == null) {
            return 0;
        }
        if (first == null) {
            return -1;
        }
        if (second == null) {
            return 1;
        }
        if (Version.isNewer(first, second)) {
            return 1;
        }
        if (Version.isNewer(second, first)) {
            return -1;
        }
        return first.compareToIgnoreCase(second);
    }

    private static String cycle(String current, List<String> options) {
        int index = options.indexOf(current);
        int next = index < 0 ? 0 : (index + 1) % options.size();
        return options.get(next);
    }

    private static String shortLabel(String value) {
        return value == null ? "все" : UiText.shortText(value, 12);
    }

    private static String nextSort(String current) {
        switch (current) {
            case "обновление":
                return "версия";
            case "версия":
                return "название";
            case "название":
                return "автор";
            case "автор":
                return "игра";
            default:
                return "обновление";
        }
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
