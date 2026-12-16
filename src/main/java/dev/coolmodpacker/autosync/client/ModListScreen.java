package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModListExporter;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public class ModListScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final List<Path> files = new ArrayList<>();
    private boolean loaded;
    private boolean exporting;
    private String status;
    private int page;

    public ModListScreen(Screen parent, State state) {
        super(UiText.literal("Список модов"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        if (!this.loaded) {
            loadFiles();
        }
        buildButtons();
    }

    private void loadFiles() {
        this.loaded = true;
        Path mods = PlatformHelper.getInstance().getModsDir();
        try {
            if (Files.isDirectory(mods)) {
                try (Stream<Path> stream = Files.list(mods)) {
                    stream.filter(Files::isRegularFile)
                        .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)))
                        .forEach(this.files::add);
                }
            }
        } catch (IOException exception) {
            this.status = "Не удалось прочитать mods: " + exception.getMessage();
        }
    }

    private void buildButtons() {
        int y = this.height - 28;
        int gap = 4;
        int width = Math.min(130, (this.width - 30 - gap * 3) / 4);
        int total = width * 4 + gap * 3;
        int left = this.width / 2 - total / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, y, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Моды"), button ->
            ScreenUtil.setScreen(new ModManageScreen(this, this.state)))
            .tooltip(UiText.literal("Отключить, включить, переименовать или удалить мод"))
            .bounds(left + width + gap, y, width, 20).build());
        Button export = Buttons.builder(UiText.literal(this.exporting ? "..." : "TXT"), button ->
            export())
            .tooltip(UiText.literal("Сохранить список файлов с SHA-512"))
            .bounds(left + (width + gap) * 2, y, width, 20).build();
        export.active = !this.exporting;
        addRenderableWidget(export);
        addRenderableWidget(Buttons.builder(UiText.literal(".mrpack"), button ->
            ScreenUtil.setScreen(new ModpackExportScreen(this, this.state)))
            .tooltip(UiText.literal("Экспортировать сборку в .mrpack"))
            .bounds(left + (width + gap) * 3, y, width, 20).build());

        int pages = pageCount();
        if (pages > 1) {
            addRenderableWidget(Buttons.builder(UiText.literal("◀"), button -> {
                if (this.page > 0) {
                    this.page--;
                    this.rebuild();
                }
            }).bounds(left, y - 24, 24, 20).build());
            addRenderableWidget(Buttons.builder(UiText.literal("▶"), button -> {
                if (this.page + 1 < pageCount()) {
                    this.page++;
                    this.rebuild();
                }
            }).bounds(left + 28, y - 24, 24, 20).build());
        }
    }

    private void export() {
        if (this.exporting) {
            return;
        }
        this.exporting = true;
        this.status = "Считаю SHA-512 и сохраняю список...";
        this.rebuild();
        Thread thread = new Thread(() -> {
            try {
                ModListExporter.Export export = ModListExporter.export(PlatformHelper.getInstance().getGameDir());
                String path = PlatformHelper.getInstance().getGameDir()
                    .relativize(export.file().toAbsolutePath()).toString().replace('\\', '/');
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.exporting = false;
                        this.status = "Сохранено (" + export.count() + "): " + path;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            } catch (Exception exception) {
                String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName()
                    : exception.getMessage();
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.exporting = false;
                        this.status = "Ошибка экспорта: " + message;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            }
        }, "AutoSync-export");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Список файлов mods", this.width / 2, 18, 0xFFFFFF);
        graphics.centeredText(this.font, "Всего: " + this.files.size(), this.width / 2, 32, 0xAAAAAA);
        int top = 50;
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(this.files.size(), from + pageSize);
        for (int i = from; i < to; i++) {
            Path file = this.files.get(i);
            int y = top + (i - from) * 13;
            String name = UiText.shortText(file.getFileName().toString(), 48);
            String size = formatBytes(sizeOf(file));
            graphics.text(this.font, name, 20, y, 0xDDDDDD, false);
            graphics.text(this.font, size, this.width - 20 - this.font.width(size), y, 0x888888, false);
        }
        if (this.files.isEmpty()) {
            graphics.centeredText(this.font, "Папка mods пуста или не найдена",
                this.width / 2, top, 0xAAAAAA);
        }
        int pages = pageCount();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 48, 0xAAAAAA);
        }
        if (this.status != null) {
            graphics.centeredText(this.font, UiText.shortText(this.status, 62),
                this.width / 2, this.height - 66, this.status.startsWith("Ошибка") ? 0xFF5555 : 0x55FF55);
        }
    }

    private int pageSize() {
        return Math.max(4, Math.min(12, (this.height - 130) / 13));
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.files.size() + size - 1) / size);
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException exception) {
            return 0;
        }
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

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
