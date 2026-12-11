package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class ConfirmScreen extends Screen {

    private final Screen parent;
    private final String heading;
    private final List<String> lines;
    private final String confirmLabel;
    private final String cancelLabel;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public ConfirmScreen(Screen parent, String heading, List<String> lines, String confirmLabel,
                         String cancelLabel, Runnable onConfirm, Runnable onCancel) {
        super(Component.literal(heading));
        this.parent = parent;
        this.heading = heading;
        this.lines = lines == null ? new ArrayList<>() : lines;
        this.confirmLabel = confirmLabel;
        this.cancelLabel = cancelLabel;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(170, (this.width - 30) / 2);
        int total = width * 2 + gap;
        int left = this.width / 2 - total / 2;
        int y = this.height - 34;
        addRenderableWidget(Button.builder(Component.literal(this.confirmLabel), button -> {
            if (this.onConfirm != null) {
                this.onConfirm.run();
            }
        }).bounds(left, y, width, 20).build());
        addRenderableWidget(Button.builder(Component.literal(this.cancelLabel), button -> {
            if (this.onCancel != null) {
                this.onCancel.run();
            } else {
                ScreenUtil.setScreen(this.parent);
            }
        }).bounds(left + width + gap, y, width, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.heading, this.width / 2, 24, 0xFFFFFF);
        int y = 48;
        for (String line : this.lines) {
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
