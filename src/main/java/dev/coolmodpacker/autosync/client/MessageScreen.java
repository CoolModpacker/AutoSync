package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Scroll-free wrapped message screen. The button label is supplied by the
 * caller and the Back button always sits in the lower left corner.
 */
public class MessageScreen extends BaseScreen {

    private final Screen parent;
    private final String heading;
    private final List<String> lines;
    private final String buttonLabel;

    public MessageScreen(Screen parent, String heading, List<String> lines, String buttonLabel) {
        super(UiText.literal(heading == null ? "" : heading));
        this.parent = parent;
        this.heading = heading == null ? "" : heading;
        this.lines = lines == null ? new ArrayList<>() : new ArrayList<>(lines);
        this.buttonLabel = buttonLabel == null || buttonLabel.trim().isEmpty()
            ? "Назад" : buttonLabel.trim();
    }

    @Override
    protected void init() {
        int width = Math.min(150, Math.max(60, this.font.width(this.buttonLabel) + 16));
        width = Math.min(width, Math.max(50, this.width - 16));
        addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, this.buttonLabel, width - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, this.height - 26, width, 20).build());
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(60, this.width - 24);
        graphics.centeredText(this.font, UiText.fit(this.font, this.heading, maxWidth),
            this.width / 2, 20, 0xFFFFFF);
        int y = 44;
        int bottom = this.height - 34;
        int lineHeight = 10;
        for (String line : this.lines) {
            List<String> wrapped = UiText.wrap(this.font, line, maxWidth);
            if (wrapped.isEmpty()) {
                y += 5;
                continue;
            }
            for (String part : wrapped) {
                if (y + lineHeight > bottom) {
                    return;
                }
                graphics.centeredText(this.font, part, this.width / 2, y, 0xDDDDDD);
                y += lineHeight;
            }
            y += 2;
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
