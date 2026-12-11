package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackDefinition;
import dev.coolmodpacker.autosync.core.PackIndex;
import dev.coolmodpacker.autosync.core.PackInfo;
import dev.coolmodpacker.autosync.core.PackManifest;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.PackUpdate;
import dev.coolmodpacker.autosync.core.PackVariant;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.UpdateEngine;
import dev.coolmodpacker.autosync.core.Version;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class PackSelectScreen extends Screen {

    private final Screen parent;
    private final State state;
    private final List<PackInfo> packs = new ArrayList<>();
    private boolean loading;
    private boolean loaded;
    private boolean selecting;
    private String status;
    private int page;

    public PackSelectScreen(Screen parent, State state) {
        super(Component.literal("Выбор сборки"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        if (!this.loaded && !this.loading) {
            loadAsync();
        }
        buildList();
        buildBottom();
    }

    private void buildList() {
        if (this.loading) {
            return;
        }
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(this.packs.size(), from + pageSize);
        int buttonWidth = Math.min(330, this.width - 40);
        int x = this.width / 2 - buttonWidth / 2;
        for (int i = from; i < to; i++) {
            PackInfo pack = this.packs.get(i);
            String label = pack.displayName();
            if (pack.description != null && !pack.description.isBlank()) {
                label += " — " + pack.description;
            }
            label = UiText.shortText(label, 48);
            addRenderableWidget(Button.builder(Component.literal(label), button -> selectPack(pack))
                .bounds(x, 52 + (i - from) * 24, buttonWidth, 20).build());
        }
    }

    private void buildBottom() {
        int y = this.height - 28;
        int gap = 4;
        int width = Math.min(170, (this.width - 30) / 2);
        int total = width * 2 + gap;
        int left = this.width / 2 - total / 2;
        addRenderableWidget(Button.builder(Component.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, y, width, 20).build());
        int pages = pageCount();
        Button next = Button.builder(Component.literal("Ещё"), button -> {
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuildWidgets();
            }
        }).bounds(left + width + gap, y, width, 20).build();
        next.active = pages > 1 && this.page + 1 < pages;
        addRenderableWidget(next);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, "Выбор сборки CoolModpacker",
            this.width / 2, 18, 0xFFFFFF);
        String text = this.status;
        if (text == null) {
            if (this.loading) {
                text = "Загрузка списка сборок...";
            } else if (this.loaded && this.packs.isEmpty()) {
                text = "В реестре пока нет сборок";
            }
        }
        if (text != null) {
            graphics.drawCenteredString(this.font, UiText.shortText(text, 58),
                this.width / 2, 34, 0xFFFF55);
        }
        int pages = pageCount();
        if (pages > 1) {
            graphics.drawCenteredString(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 44, 0xAAAAAA);
        }
    }

    private void loadAsync() {
        this.loading = true;
        this.status = "Загрузка списка сборок...";
        Thread thread = new Thread(() -> {
            try {
                PackIndex index = PackService.fetchIndex();
                List<PackInfo> found = new ArrayList<>();
                for (PackInfo pack : index.packs) {
                    if (pack != null && pack.isValid()) {
                        found.add(pack);
                    }
                }
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.packs.clear();
                        this.packs.addAll(found);
                        this.loading = false;
                        this.loaded = true;
                        this.status = found.isEmpty() ? "В реестре пока нет сборок" : null;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuildWidgets();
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
                        this.loading = false;
                        this.loaded = true;
                        this.status = "Не удалось получить список: " + message;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuildWidgets();
                        }
                    });
                }
            }
        }, "AutoSync-packs");
        thread.setDaemon(true);
        thread.start();
    }

    private void selectPack(PackInfo pack) {
        if (this.selecting) {
            return;
        }
        this.selecting = true;
        this.status = "Загрузка " + pack.displayName() + "...";
        this.rebuildWidgets();
        PlatformHelper platform = PlatformHelper.getInstance();
        Thread thread = new Thread(() -> {
            try {
                PackDefinition definition = PackService.fetchDefinition(pack);
                String key = PackService.platformKey(platform);
                PackVariant variant = definition.variant(key);
                if (variant == null) {
                    throw new IllegalStateException("Для " + key + " нет варианта этой сборки");
                }
                PackManifest manifest = PackService.fetchManifest(pack, variant, key);
                PackUpdate update = new PackUpdate();
                update.info = pack;
                update.definition = definition;
                update.variant = variant;
                update.manifest = manifest;
                update.currentVersion = this.state.installedPackVersion;
                update.variantKey = key;
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.selecting = false;
                        this.status = null;
                        showConfirm(update);
                    });
                }
            } catch (Exception exception) {
                String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName()
                    : exception.getMessage();
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.selecting = false;
                        this.status = "Ошибка: " + message;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuildWidgets();
                        }
                    });
                }
            }
        }, "AutoSync-pack-info");
        thread.setDaemon(true);
        thread.start();
    }

    private void showConfirm(PackUpdate update) {
        String newVersion = update.variant != null && update.variant.version != null
            ? update.variant.version
            : update.manifest.version;
        String oldVersion = this.state.installedPackVersion;
        boolean samePack = this.state.selectedPack != null && this.state.selectedPack.equals(update.info.id);
        boolean newer = Version.isNewer(newVersion, oldVersion);
        String label = samePack ? (newer ? "Обновить" : "Переустановить") : "Установить";
        List<String> lines = new ArrayList<>();
        lines.add("Сборка: " + update.info.displayName());
        lines.add("Версия: " + UiText.shortText(String.valueOf(newVersion), 30));
        lines.add("Вариант: " + update.variantKey);
        lines.add("Файлов: " + update.manifest.files.size());
        lines.add("Старые файлы будут сохранены в autosync/backups.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Установка сборки", lines,
            label, "Отмена",
            () -> ScreenUtil.setScreen(new ProgressScreen(this, this.state, "Установка сборки",
                listener -> UpdateEngine.applyPack(PlatformHelper.getInstance(), this.state, update, listener))),
            () -> ScreenUtil.setScreen(this)));
    }

    private int pageSize() {
        return Math.max(3, Math.min(6, (this.height - 100) / 24));
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (this.packs.size() + size - 1) / size);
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
