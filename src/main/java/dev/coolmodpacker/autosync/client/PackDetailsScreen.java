package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackDefinition;
import dev.coolmodpacker.autosync.core.PackInfo;
import dev.coolmodpacker.autosync.core.PackManifest;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.PackUpdate;
import dev.coolmodpacker.autosync.core.PackVariant;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.UpdateEngine;
import dev.coolmodpacker.autosync.core.publish.CommunityVerifier;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class PackDetailsScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final PackInfo info;
    private PackDefinition definition;
    private PackVariant variant;
    private PackManifest manifest;
    private String status;
    private boolean loading;
    private boolean installing;
    private String verifyStatus;
    private boolean verifyOk;

    public PackDetailsScreen(Screen parent, State state, PackInfo info) {
        super(Component.literal(info.displayName()));
        this.parent = parent;
        this.state = state;
        this.info = info;
    }

    @Override
    protected void init() {
        if (this.definition == null && !this.loading) {
            loadAsync();
        }
        int bottom = this.height - 28;
        int gap = 4;
        int width = Math.min(130, (this.width - 30) / 3);
        int total = width * 3 + gap * 2;
        int left = this.width / 2 - total / 2;
        Button install = Buttons.builder(Component.literal(installLabel()), button -> install())
            .bounds(left, bottom, width, 20).build();
        install.active = this.definition != null && this.variant != null && !this.installing;
        addRenderableWidget(install);
        Button screenshots = Buttons.builder(Component.literal("Скриншоты"), button -> {
            List<String> urls = images();
            if (!urls.isEmpty()) {
                ScreenUtil.setScreen(new ImageScreen(this, info.displayName(), urls, 0));
            }
        }).bounds(left + width + gap, bottom, width, 20).build();
        screenshots.active = !images().isEmpty();
        addRenderableWidget(screenshots);
        addRenderableWidget(Buttons.builder(Component.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left + (width + gap) * 2, bottom, width, 20).build());
    }

    private List<String> images() {
        List<String> result = new ArrayList<>();
        if (this.info.bannerUrl() != null && !this.info.bannerUrl().trim().isEmpty()) {
            result.add(this.info.bannerUrl());
        }
        result.addAll(this.info.screenshotUrls());
        return result;
    }

    private void loadAsync() {
        this.loading = true;
        this.status = "Загрузка сборки...";
        String key = PackService.platformKey(PlatformHelper.getInstance());
        Thread thread = new Thread(() -> {
            try {
                PackDefinition loaded = PackService.fetchDefinition(this.info);
                PackVariant found = loaded.variant(key);
                PackManifest loadedManifest = null;
                if (found != null) {
                    loadedManifest = PackService.fetchManifest(this.info, found, key);
                }
                CommunityVerifier.Result verify = CommunityVerifier.verify(this.info, loaded, key, loadedManifest);
                PackDefinition finalDefinition = loaded;
                PackVariant finalVariant = found;
                PackManifest finalManifest = loadedManifest;
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.definition = finalDefinition;
                        this.variant = finalVariant;
                        this.manifest = finalManifest;
                        this.verifyStatus = verify.message;
                        this.verifyOk = verify.ok;
                        this.loading = false;
                        this.status = finalVariant == null
                            ? "Для " + key + " нет варианта этой сборки" : null;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuildWidgets();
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
                        this.status = "Ошибка: " + message;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuildWidgets();
                        }
                    });
                }
            }
        }, "AutoSync-pack-details");
        thread.setDaemon(true);
        thread.start();
    }

    private void install() {
        if (this.definition == null || this.variant == null || this.manifest == null || this.installing) {
            return;
        }
        this.installing = true;
        this.rebuildWidgets();
        String key = PackService.platformKey(PlatformHelper.getInstance());
        PackUpdate update = new PackUpdate();
        update.info = this.info;
        update.definition = this.definition;
        update.variant = this.variant;
        update.manifest = this.manifest;
        update.currentVersion = this.state.installedPackVersion;
        update.variantKey = key;
        String label = this.info.id.equals(this.state.selectedPack) ? "Обновить" : "Установить";
        List<String> lines = new ArrayList<>();
        lines.add("Сборка: " + this.info.displayName());
        lines.add("Версия: " + version());
        lines.add("Автор: " + this.info.authorName());
        lines.add("Контакт: " + (this.info.contact == null ? "не указан" : this.info.contact));
        lines.add("Файлов: " + this.manifest.files.size());
        if (this.info.community) {
            lines.add("Подпись: " + (this.verifyOk ? "проверена" : "не проверена"));
        }
        lines.add("Старые файлы будут сохранены в autosync/backups.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Установка сборки", lines,
            label, "Отмена",
            () -> ScreenUtil.setScreen(new ProgressScreen(this, this.state, "Установка сборки",
                listener -> UpdateEngine.applyPack(PlatformHelper.getInstance(), this.state, update, listener))),
            () -> ScreenUtil.setScreen(this)));
    }

    private String installLabel() {
        return this.info.id.equals(this.state.selectedPack) ? "Обновить" : "Установить";
    }

    private String version() {
        if (this.variant != null && this.variant.version != null && !this.variant.version.trim().isEmpty()) {
            return this.variant.version;
        }
        return this.manifest == null ? "?" : String.valueOf(this.manifest.version);
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, UiText.shortText(this.info.displayName(), 54),
            this.width / 2, 14, 0xFFFFFF);
        int left = 20;
        Object icon = PackIcons.get(this.info.iconUrl());
        if (icon != null) {
            graphics.image(icon, left, 32, 48, 48);
        } else {
            graphics.fill(left, 32, left + 48, 80, 0xFF2A2F3A);
            String letter = this.info.displayName().isEmpty() ? "?"
                : this.info.displayName().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            graphics.centeredText(this.font, letter, left + 24, 49, 0xFFCCCCCC);
        }
        int textX = left + 58;
        graphics.text(this.font, "Автор: " + this.info.authorName(), textX, 34, 0xFFE0E0E0, false);
        graphics.text(this.font, "Контакт: " + (this.info.contact == null ? "не указан" : this.info.contact),
            textX, 46, 0xFFAAAAAA, false);
        graphics.text(this.font, "Версия: " + version(), textX, 58, 0xFFE0E0E0, false);
        StringBuilder meta = new StringBuilder();
        if (this.info.loaders != null && !this.info.loaders.isEmpty()) {
            meta.append("Загрузчики: ").append(String.join(", ", this.info.loaders));
        }
        if (this.info.minecraft != null && !this.info.minecraft.isEmpty()) {
            if (meta.length() > 0) {
                meta.append("   ");
            }
            meta.append("MC: ").append(String.join(", ", this.info.minecraft));
        }
        graphics.text(this.font, UiText.shortText(meta.toString(), 70), textX, 70, 0xFFAAAAAA, false);
        if (this.info.updatedAt != null && !this.info.updatedAt.trim().isEmpty()) {
            graphics.text(this.font, "Обновлено: " + this.info.updatedAt,
                textX, 82, 0xFF888888, false);
        }
        int y = 96;
        String description = this.info.description;
        if (description == null || description.trim().isEmpty()) {
            description = "Описание не указано.";
        }
        for (String line : UiText.wrap(description, 74)) {
            if (y > this.height - 92) {
                break;
            }
            graphics.text(this.font, line, left, y, 0xFFDDDDDD, false);
            y += 10;
        }
        if (this.status != null) {
            graphics.centeredText(this.font, UiText.shortText(this.status, 70),
                this.width / 2, this.height - 64, 0xFFFF55);
        } else if (this.verifyStatus != null) {
            graphics.centeredText(this.font, UiText.shortText(this.verifyStatus, 70),
                this.width / 2, this.height - 64, this.verifyOk ? 0x55FF55 : 0xFF7777);
        }
        if (this.info.community) {
            graphics.centeredText(this.font, "Сборка сообщества: ключ + proof.json",
                this.width / 2, this.height - 52, 0xFF888888);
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
