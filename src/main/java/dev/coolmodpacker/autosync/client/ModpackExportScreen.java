package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModpackExporter;
import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Exports the current instance as a Modrinth .mrpack. Known mods go to the
 * index, unknown jars and configs go to overrides.
 */
public class ModpackExportScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private EditBox nameBox;
    private EditBox versionBox;
    private EditBox loaderBox;
    private String name = "AutoSync Pack";
    private String version = "1.0.0";
    private String loaderVersion = "";
    private boolean includeConfig = true;
    private boolean busy;
    private String status;
    private final List<String> details = new ArrayList<>();

    public ModpackExportScreen(Screen parent, State state) {
        super(UiText.literal("Экспорт сборки"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        int width = Math.min(320, this.width - 40);
        int x = this.width / 2 - width / 2;
        this.nameBox = new EditBox(this.font, x, 38, width, 20, UiText.literal("Название"));
        this.nameBox.setMaxLength(80);
        this.nameBox.setValue(this.name);
        this.addRenderableWidget(this.nameBox);

        this.versionBox = new EditBox(this.font, x, 72, width, 20, UiText.literal("Версия"));
        this.versionBox.setMaxLength(40);
        this.versionBox.setValue(this.version);
        this.addRenderableWidget(this.versionBox);

        this.loaderBox = new EditBox(this.font, x, 106, width, 20, UiText.literal("Версия загрузчика"));
        this.loaderBox.setMaxLength(40);
        this.loaderBox.setValue(this.loaderVersion);
        EditBoxes.hint(this.loaderBox, UiText.literal("Необязательно, например 21.1.200"));
        this.addRenderableWidget(this.loaderBox);

        addRenderableWidget(Buttons.builder(UiText.literal(this.includeConfig
                ? "Конфиги: включить" : "Конфиги: не включать"),
            button -> {
                this.captureFields();
                this.includeConfig = !this.includeConfig;
                this.rebuild();
            }).bounds(x, 132, width, 20).build());

        Button export = Buttons.builder(UiText.literal(this.busy ? "Экспорт..." : "Экспортировать"),
            button -> export()).bounds(x, 158, width, 20).build();
        export.active = !this.busy;
        this.addRenderableWidget(export);

        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(x, this.height - 28, width, 20).build());
    }

    private void export() {
        if (this.busy) {
            return;
        }
        this.captureFields();
        this.busy = true;
        this.status = "Подготовка экспорта...";
        this.details.clear();
        this.rebuild();
        String name = this.name;
        String version = this.version;
        String loaderVersion = this.loaderVersion;
        boolean config = this.includeConfig;
        PlatformHelper platform = PlatformHelper.getInstance();
        Thread thread = new Thread(() -> {
            ModpackExporter.Result exported = null;
            String error = null;
            try {
                exported = ModpackExporter.export(platform.getGameDir(), name, version,
                    loaderVersion, config, platform.getPlatformName(),
                    platform.getMinecraftVersion(), new ProgressListener() {
                        @Override
                        public void update(String message, long done, long total) {
                            ModpackExportScreen.this.status = message;
                        }
                    });
            } catch (Exception exception) {
                error = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            }
            ModpackExporter.Result finalExported = exported;
            String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка экспорта: " + finalError;
                    } else if (finalExported != null) {
                        Path relative = platform.getGameDir().relativize(
                            finalExported.file.toAbsolutePath());
                        this.status = "Готово: " + relative.toString().replace('\\', '/');
                        this.details.add("Модов: " + finalExported.totalMods
                            + " • в индексе: " + finalExported.indexedMods
                            + " • в overrides: " + finalExported.overrideMods
                            + " • конфигов: " + finalExported.configFiles);
                        this.details.addAll(finalExported.warnings);
                        if (!finalExported.unresolved.isEmpty()) {
                            String text = "Не найдены на Modrinth: "
                                + join(finalExported.unresolved, 10);
                            if (finalExported.unresolved.size() > 10) {
                                text += " и ещё " + (finalExported.unresolved.size() - 10);
                            }
                            this.details.add(text);
                        }
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-mrpack");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Экспорт сборки в .mrpack", this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        graphics.centeredText(this.font, "Название сборки", this.width / 2, 28, 0xAAAAAA);
        graphics.centeredText(this.font, "Версия сборки", this.width / 2, 62, 0xAAAAAA);
        graphics.centeredText(this.font, "Версия загрузчика", this.width / 2, 96, 0xAAAAAA);
        if (this.status != null) {
            int color = this.status.startsWith("Ошибка") ? 0xFF5555
                : this.status.startsWith("Готово") ? 0x55FF55 : 0xFFFF55;
            graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
                this.width / 2, 184, color);
        }
        int y = 198;
        for (String line : this.details) {
            if (y > this.height - 32) {
                break;
            }
            graphics.centeredText(this.font, UiText.shortText(line, maxChars),
                this.width / 2, y, 0x999999);
            y += 10;
        }
        graphics.centeredText(this.font,
            UiText.shortText("Моды с Modrinth попадут в индекс, остальные в overrides",
                maxChars),
            this.width / 2, this.height - 44, 0xFF777777);
    }

    private void captureFields() {
        if (this.nameBox != null) {
            this.name = this.nameBox.getValue();
        }
        if (this.versionBox != null) {
            this.version = this.versionBox.getValue();
        }
        if (this.loaderBox != null) {
            this.loaderVersion = this.loaderBox.getValue();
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

    private static String join(List<String> values, int limit) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < values.size() && i < limit; i++) {
            if (i > 0) {
                text.append(", ");
            }
            text.append(values.get(i));
        }
        return text.toString();
    }
}
