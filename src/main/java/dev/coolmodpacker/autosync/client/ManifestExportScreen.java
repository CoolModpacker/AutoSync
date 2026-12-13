package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.ManifestExporter;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class ManifestExportScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final AnalysisResult result;
    private EditBox version;
    private boolean busy;
    private String status;
    private List<String> unresolved = new ArrayList<>();

    public ManifestExportScreen(Screen parent, State state, AnalysisResult result) {
        super(Component.literal("Экспорт манифеста"));
        this.parent = parent;
        this.state = state;
        this.result = result;
    }

    @Override
    protected void init() {
        if (this.result == null) {
            this.status = "Сначала выполните сканирование.";
        }
        int width = Math.min(280, this.width - 40);
        int x = this.width / 2 - width / 2;
        this.version = new EditBox(this.font, x, 48, width, 20, Component.literal("Версия"));
        this.version.setMaxLength(32);
        this.version.setValue("1.0.0");
        EditBoxes.hint(this.version, Component.literal("Версия сборки, например 1.0.0"));
        this.addRenderableWidget(this.version);

        Button export = Buttons.builder(Component.literal("Экспорт"), button -> export())
            .bounds(x, 76, width, 20).build();
        export.active = this.result != null && !this.busy;
        this.addRenderableWidget(export);
        this.addRenderableWidget(Buttons.builder(Component.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(x, this.height - 28, width, 20).build());
    }

    private void export() {
        if (this.result == null || this.busy) {
            return;
        }
        this.busy = true;
        this.status = "Экспорт манифеста...";
        this.rebuildWidgets();
        String value = this.version.getValue().trim();
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        String loader = PlatformHelper.getInstance().getPlatformName();
        String gameVersion = PlatformHelper.getInstance().getMinecraftVersion();
        Thread thread = new Thread(() -> {
            ManifestExporter.Result exported = null;
            String text;
            try {
                exported = ManifestExporter.export(gameDir, this.result, value, loader, gameVersion, null);
                text = "Готово: " + gameDir.relativize(exported.path)
                    + (exported.complete ? " • все моды найдены"
                    : " • не найдено: " + exported.unresolved.size());
            } catch (Exception exception) {
                text = "Ошибка: " + (exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
            }
            ManifestExporter.Result finalExported = exported;
            String finalText = text;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    this.status = finalText;
                    this.unresolved = finalExported == null
                        ? new ArrayList<>() : new ArrayList<>(finalExported.unresolved);
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuildWidgets();
                    }
                });
            }
        }, "AutoSync-manifest");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Экспорт манифеста", this.width / 2, 16, 0xFFFFFF);
        graphics.centeredText(this.font, "Манифест создаётся для текущей платформы: "
                + PlatformHelper.getInstance().getPlatformName() + "-"
                + PlatformHelper.getInstance().getMinecraftVersion(),
            this.width / 2, 32, 0xFFAAAAAA);
        if (this.status != null) {
            graphics.centeredText(this.font, UiText.shortText(this.status, 76),
                this.width / 2, 106, 0xFFFF55);
        }
        int y = 128;
        for (String line : this.unresolved) {
            if (y > this.height - 48) {
                graphics.text(this.font, "…", 20, y, 0xFF888888, false);
                break;
            }
            graphics.text(this.font, UiText.shortText("Не найден URL: " + line, 80),
                20, y, 0xFF7777, false);
            y += 10;
        }
        graphics.centeredText(this.font, "URL берутся из Modrinth по SHA-512 или из autosync/publish/sources.json",
            this.width / 2, this.height - 44, 0xFF777777);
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
