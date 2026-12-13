package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else if >=1.20 {
/*import net.minecraft.client.gui.GuiGraphics;
*///?} else {
/*import com.mojang.blaze3d.vertex.PoseStack;
*///?}

/**
 * Compatibility base for screens. Minecraft 26.x replaced {@code render}
 * with {@code extractRenderState} and renamed the drawing methods, while
 * 1.19.2 still draws through a {@code PoseStack}.
 */
public abstract class BaseScreen extends Screen {

    protected BaseScreen(Component title) {
        super(title);
    }

    protected abstract void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick);

    protected void rebuild() {
        //? if >=1.19.2 {
        this.rebuildWidgets();
        //?} else {
        /*this.init(net.minecraft.client.Minecraft.getInstance(), this.width, this.height);
        *///?}
    }

    //? if >=26.4 {
    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        renderContent(new UiGraphics(graphics), graphics.mouseX(), graphics.mouseY(),
            graphics.partialTicks());
    }
    //?} else if >=26.1 {
    /*@Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        renderContent(new UiGraphics(graphics), mouseX, mouseY, partialTick);
    }
    *///?} else if >=1.20 {
    /*@Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderContent(new UiGraphics(graphics), mouseX, mouseY, partialTick);
    }
    *///?} else {
    /*@Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        super.render(poseStack, mouseX, mouseY, partialTick);
        renderContent(new UiGraphics(poseStack), mouseX, mouseY, partialTick);
    }
    *///?}
}
