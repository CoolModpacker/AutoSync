package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModFileService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Pick a jar in the mods folder to disable, enable, rename or remove.
 * Adapted from the file management commands of Auto-Modpacker.
 */
public class ModManageScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final List<String> files = new ArrayList<>();
    private String status;
    private int page;

    public ModManageScreen(Screen parent, State state) {
        this(parent, state, null);
    }

    public ModManageScreen(Screen parent, State state, String status) {
        super(UiText.literal("Управление модами"));
        this.parent = parent;
        this.state = state;
        this.status = status;
    }

    public Screen listParent() {
        return this.parent;
    }

    @Override
    protected void init() {
        this.files.clear();
        loadFiles();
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
        int to = Math.min(this.files.size(), from + pageSize);
        int maxChars = Math.max(16, width / 6 - 4);
        for (int i = from; i < to; i++) {
            final String name = this.files.get(i);
            String label = (ModFileService.isDisabled(name) ? "[выкл] " : "") + name;
            addRenderableWidget(Buttons.builder(UiText.literal(UiText.shortText(label, maxChars)),
                button -> open(new ModFileScreen(this.parent, this.state, name)))
                .bounds(x, 62 + (i - from) * 22, width, 20).build());
        }

        int gap = 4;
        int bottom = this.height - 28;
        int row2 = bottom - 24;
        int buttonWidth = Math.min(140, (this.width - 30 - gap * 2) / 3);
        int left = this.width / 2 - (buttonWidth * 3 + gap * 2) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Поиск"), button ->
            ScreenUtil.setScreen(new ModSearchScreen(this, this.state)))
            .bounds(left + buttonWidth + gap, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Корзина"), button ->
            ScreenUtil.setScreen(new ModTrashScreen(this, this.state)))
            .bounds(left + (buttonWidth + gap) * 2, bottom, buttonWidth, 20).build());

        addRenderableWidget(Buttons.builder(UiText.literal("Очистка .old"), button ->
            ScreenUtil.setScreen(new ModCleanupScreen(this, this.state)))
            .tooltip(UiText.literal("Удалить старые файлы .old"))
            .bounds(left, row2, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("История"), button ->
            ScreenUtil.setScreen(new AnalysisHistoryScreen(this, this.state, false)))
            .tooltip(UiText.literal("Снимки анализа и сравнение"))
            .bounds(left + buttonWidth + gap, row2, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Обновить"), button -> {
            this.status = null;
            this.rebuild();
        }).bounds(left + (buttonWidth + gap) * 2, row2, buttonWidth, 20).build());

        int navWidth = Math.min(140, (this.width - 30 - gap * 2) / 3);
        int navLeft = this.width / 2 - (navWidth * 3 + gap * 2) / 2;
        int navY = row2 - 24;
        Button previous = Buttons.builder(UiText.literal("◀"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(navLeft, navY, navWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        addRenderableWidget(Buttons.builder(UiText.literal("Стр. " + (this.page + 1) + " из " + pages),
            button -> { })
            .bounds(navLeft + navWidth + gap, navY, navWidth, 20).build());
        Button next = Buttons.builder(UiText.literal("▶"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(navLeft + (navWidth + gap) * 2, navY, navWidth, 20).build();
        next.active = this.page + 1 < pages;
        addRenderableWidget(next);
    }

    private void open(Screen screen) {
        ScreenUtil.setScreen(screen);
    }

    private void loadFiles() {
        Path mods = PlatformHelper.getInstance().getModsDir();
        try {
            if (Files.isDirectory(mods)) {
                try (Stream<Path> stream = Files.list(mods)) {
                    stream.filter(Files::isRegularFile)
                        .map(path -> path.getFileName().toString())
                        .filter(ModFileService::isJarName)
                        .sorted(Comparator.comparing(name -> name.toLowerCase(Locale.ROOT)))
                        .forEach(this.files::add);
                }
            }
        } catch (IOException exception) {
            this.status = "Не удалось прочитать mods: " + exception.getMessage();
        }
    }

    private int pageSize() {
        return Math.max(1, (this.height - 170) / 22);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.files.size() + size - 1) / size);
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Управление модами", this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, "Найдено jar: " + this.files.size(),
            this.width / 2, 30, 0xAAAAAA);
        int maxChars = Math.max(20, this.width / 6 - 4);
        graphics.centeredText(this.font,
            UiText.shortText("Выберите файл, чтобы отключить, включить, переименовать или удалить его",
                maxChars),
            this.width / 2, 44, 0xFFCC88);
        if (this.files.isEmpty()) {
            graphics.centeredText(this.font, "В папке mods нет jar-файлов",
                this.width / 2, 70, 0xAAAAAA);
        }
        if (this.status != null) {
            int color = this.status.startsWith("Ошибка") ? 0xFF5555 : 0x55FF55;
            graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
                this.width / 2, this.height - 94, color);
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
