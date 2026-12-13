package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackIndex;
import dev.coolmodpacker.autosync.core.PackInfo;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Hub for the pack catalogue, publishing tools and the Auto-Modpacker
 * analysis. The main menu only needs UPD and СБОРКИ.
 */
public class PacksScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private String summary = "Каталог сборок, публикации и анализ";
    private boolean loading;
    private int loadedPacks = -1;

    public PacksScreen(Screen parent, State state) {
        super(Component.literal("Сборки"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        int gap = 6;
        int width = Math.min(150, (this.width - 40 - gap * 2) / 3);
        int total = width * 3 + gap * 2;
        int left = this.width / 2 - total / 2;
        int y = 40;
        addRenderableWidget(Buttons.builder(Component.literal("Сборки"), button ->
            ScreenUtil.setScreen(new PackCatalogScreen(this, this.state)))
            .bounds(left, y, width, 24).build());
        addRenderableWidget(Buttons.builder(Component.literal("Публикации"), button ->
            ScreenUtil.setScreen(new PublicationsScreen(this, this.state)))
            .bounds(left + width + gap, y, width, 24).build());
        addRenderableWidget(Buttons.builder(Component.literal("AM"), button ->
            ScreenUtil.setScreen(new AnalysisScreen(this, this.state)))
            .bounds(left + (width + gap) * 2, y, width, 24).build());

        int bottom = this.height - 30;
        addRenderableWidget(Buttons.builder(Component.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - 90, bottom, 180, 20).build());

        if (!this.loading && this.loadedPacks < 0) {
            loadSummary();
        }
    }

    private void loadSummary() {
        this.loading = true;
        Thread thread = new Thread(() -> {
            String text;
            int count = -1;
            try {
                PackIndex index = PackService.fetchIndex();
                count = index.packs.size();
                int authors = index.authors().size();
                text = "Сборок: " + count + " • авторов: " + authors
                    + (this.state.selectedPack == null ? "" : " • выбрана: " + this.state.selectedPack);
            } catch (Exception exception) {
                text = "Каталог недоступен: " + (exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
            }
            String finalText = text;
            int finalCount = count;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.summary = finalText;
                    this.loadedPacks = finalCount;
                    this.loading = false;
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuildWidgets();
                    }
                });
            }
        }, "AutoSync-packs-summary");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "СБОРКИ", this.width / 2, 16, 0xFFFFFF);
        for (String line : UiText.wrap(this.summary, 72)) {
            graphics.centeredText(this.font, line, this.width / 2, 78, 0xAAAAAA);
        }
        graphics.centeredText(this.font, "Сборки — каталог по авторам",
            this.width / 2, 112, 0xE0E0E0);
        graphics.centeredText(this.font, "Публикации — история, ключ владельца и PR",
            this.width / 2, 126, 0xE0E0E0);
        graphics.centeredText(this.font, "AM — анализ Auto-Modpacker (MIT)",
            this.width / 2, 140, 0xE0E0E0);
        if (this.state.selectedPack != null && !this.state.selectedPack.trim().isEmpty()) {
            graphics.centeredText(this.font, "Текущая сборка: " + this.state.selectedPack,
                this.width / 2, this.height - 52, 0x55FF55);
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
