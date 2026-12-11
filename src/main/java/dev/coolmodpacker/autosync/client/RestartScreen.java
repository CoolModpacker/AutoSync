package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ApplyResult;
import dev.coolmodpacker.autosync.core.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class RestartScreen extends Screen {

    private final Screen parent;
    private final State state;
    private final ApplyResult result;

    public RestartScreen(Screen parent, State state, ApplyResult result) {
        super(Component.literal("Нужен перезапуск"));
        this.parent = parent;
        this.state = state;
        this.result = result;
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(170, (this.width - 30) / 2);
        int total = width * 2 + gap;
        int left = this.width / 2 - total / 2;
        int y = this.height - 34;
        addRenderableWidget(Button.builder(Component.literal("Выйти из игры"), button -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.stop();
            }
        }).bounds(left, y, width, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left + width + gap, y, width, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, "Нужен перезапуск игры",
            this.width / 2, 24, 0xFFFF55);
        List<String> lines = new ArrayList<>();
        lines.add(this.result.message);
        if (this.result.manualInstall && this.result.manualJar != null) {
            lines.add("Новый jar: " + this.result.manualJar.toAbsolutePath());
        } else {
            lines.add("Игра загрузила старые классы. Закройте игру и запустите её снова.");
        }
        if (this.result.backupDir != null) {
            lines.add("Резервная копия: " + this.result.backupDir.toAbsolutePath());
        }
        if (this.result.warnings != null) {
            lines.addAll(this.result.warnings);
        }
        int y = 54;
        for (String line : lines) {
            for (String wrapped : UiText.wrap(line, 58)) {
                if (y > this.height - 58) {
                    break;
                }
                graphics.drawCenteredString(this.font, wrapped, this.width / 2, y, 0xDDDDDD);
                y += 12;
            }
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
