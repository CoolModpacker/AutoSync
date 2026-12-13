package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.Font;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}

/**
 * Thin wrapper over the per-version GUI drawing API.
 */
public final class UiGraphics {

    //? if >=26.1 {
    private final GuiGraphicsExtractor delegate;

    UiGraphics(GuiGraphicsExtractor delegate) {
        this.delegate = delegate;
    }

    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        this.delegate.text(font, text, x, y, color, shadow);
    }

    public void centeredText(Font font, String text, int centerX, int y, int color) {
        this.delegate.centeredText(font, text, centerX, y, color);
    }

    public void fill(int x1, int y1, int x2, int y2, int color) {
        this.delegate.fill(x1, y1, x2, y2, color);
    }

    public void image(Object texture, int x, int y, int width, int height) {
        if (texture == null || width <= 0 || height <= 0) {
            return;
        }
        this.delegate.blit((net.minecraft.resources.Identifier) texture,
            x, y, width, height, 0.0F, 1.0F, 0.0F, 1.0F);
    }
    //?} else {
    /*private final GuiGraphics delegate;

    UiGraphics(GuiGraphics delegate) {
        this.delegate = delegate;
    }

    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        this.delegate.drawString(font, text, x, y, color, shadow);
    }

    public void centeredText(Font font, String text, int centerX, int y, int color) {
        this.delegate.drawCenteredString(font, text, centerX, y, color);
    }

    public void fill(int x1, int y1, int x2, int y2, int color) {
        this.delegate.fill(x1, y1, x2, y2, color);
    }

    //? if >=1.21.11 {
    public void image(Object texture, int x, int y, int width, int height) {
        if (texture == null || width <= 0 || height <= 0) {
            return;
        }
        this.delegate.blit((net.minecraft.resources.Identifier) texture,
            x, y, width, height, 0.0F, 1.0F, 0.0F, 1.0F);
    }
    //?} else {
    public void image(Object texture, int x, int y, int width, int height) {
        if (texture == null || width <= 0 || height <= 0) {
            return;
        }
        this.delegate.blit((net.minecraft.resources.ResourceLocation) texture,
            x, y, 0, 0, width, height);
    }
    //?}
    *///?}
}
