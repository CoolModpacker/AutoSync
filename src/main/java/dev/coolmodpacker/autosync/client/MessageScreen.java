package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class MessageScreen extends Screen {

    private final Screen parent;
    private final String heading;
    private final List<String> lines;

    public MessageScreen(Screen parent, String heading, List<String> lines, String buttonLabel) {
        super(Component.literal(heading));
        this.parent = parent;
        this.heading = heading;
        this.lines = lines == null ? new ArrayList<>() : lines;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - 100, this.height - 34, 200, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.heading, this.width / 2, 24, 0xFFFFFF);
        int y = 50;
        for (String line : this.lines) {
            for (String wrapped : UiText.wrap(line, 60)) {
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
