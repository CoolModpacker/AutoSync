package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.Font;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else if >=1.20 {
/*import net.minecraft.client.gui.GuiGraphics;
*///?} else {
/*import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiComponent;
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
    //?} else if >=1.20 {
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

    public void image(Object texture, int x, int y, int width, int height) {
        if (texture == null || width <= 0 || height <= 0) {
            return;
        }
        int[] size = PackIcons.size(texture);
        int textureWidth = size == null ? 256 : size[0];
        int textureHeight = size == null ? 256 : size[1];
        //? if >=1.21.11 {
        this.delegate.blit((net.minecraft.resources.Identifier) texture,
            x, y, width, height, 0.0F, 1.0F, 0.0F, 1.0F);
        //?} else {
        this.delegate.blit((net.minecraft.resources.ResourceLocation) texture,
            x, y, width, height, 0.0F, 0.0F, textureWidth, textureHeight,
            textureWidth, textureHeight);
        //?}
    }
    *///?} else if >=1.18 {
    /*private final PoseStack delegate;

    UiGraphics(PoseStack delegate) {
        this.delegate = delegate;
    }

    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        if (shadow) {
            font.drawShadow(this.delegate, text, x, y, color);
        } else {
            font.draw(this.delegate, text, x, y, color);
        }
    }

    public void centeredText(Font font, String text, int centerX, int y, int color) {
        GuiComponent.drawCenteredString(this.delegate, font, text, centerX, y, color);
    }

    public void fill(int x1, int y1, int x2, int y2, int color) {
        GuiComponent.fill(this.delegate, x1, y1, x2, y2, color);
    }

    public void image(Object texture, int x, int y, int width, int height) {
        if (texture == null || width <= 0 || height <= 0) {
            return;
        }
        int[] size = PackIcons.size(texture);
        int textureWidth = size == null ? 256 : size[0];
        int textureHeight = size == null ? 256 : size[1];
        net.minecraft.resources.ResourceLocation location =
            (net.minecraft.resources.ResourceLocation) texture;
        com.mojang.blaze3d.systems.RenderSystem.setShader(
            net.minecraft.client.renderer.GameRenderer::getPositionTexShader);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, location);
        GuiComponent.blit(this.delegate, x, y, width, height, 0.0F, 0.0F,
            textureWidth, textureHeight, textureWidth, textureHeight);
    }
    *///?} else {
    /*private final PoseStack delegate;

    UiGraphics(PoseStack delegate) {
        this.delegate = delegate;
    }

    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        if (shadow) {
            font.drawShadow(this.delegate, text, x, y, color);
        } else {
            font.draw(this.delegate, text, x, y, color);
        }
    }

    public void centeredText(Font font, String text, int centerX, int y, int color) {
        GuiComponent.drawCenteredString(this.delegate, font, text, centerX, y, color);
    }

    public void fill(int x1, int y1, int x2, int y2, int color) {
        GuiComponent.fill(this.delegate, x1, y1, x2, y2, color);
    }

    public void image(Object texture, int x, int y, int width, int height) {
        if (texture == null || width <= 0 || height <= 0) {
            return;
        }
        int[] size = PackIcons.size(texture);
        int textureWidth = size == null ? 256 : size[0];
        int textureHeight = size == null ? 256 : size[1];
        net.minecraft.resources.ResourceLocation location =
            (net.minecraft.resources.ResourceLocation) texture;
        net.minecraft.client.Minecraft.getInstance().getTextureManager().bind(location);
        com.mojang.blaze3d.systems.RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GuiComponent.blit(this.delegate, x, y, width, height, 0.0F, 0.0F,
            textureWidth, textureHeight, textureWidth, textureHeight);
    }
    *///?}
}
