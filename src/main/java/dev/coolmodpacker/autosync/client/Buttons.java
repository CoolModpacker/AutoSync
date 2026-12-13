package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.components.Button;
//? if >=1.20 {
import net.minecraft.client.gui.components.Tooltip;
//?}
import net.minecraft.network.chat.Component;

/**
 * Version-neutral button factory. Minecraft 1.19.2 has no
 * {@code Button.builder} and no {@code setPosition}, so the shared screens
 * go through this helper instead of the per-version API.
 */
public final class Buttons {

    private Buttons() {
    }

    public static Builder builder(Component label, Button.OnPress onPress) {
        return new Builder(label, onPress);
    }

    public static void move(Button button, int x, int y) {
        //? if >=1.20 {
        button.setPosition(x, y);
        //?} else {
        /*button.x = x;
        button.y = y;
        *///?}
    }

    public static void tooltip(Button button, Component tooltip) {
        //? if >=1.20 {
        button.setTooltip(Tooltip.create(tooltip));
        //?} else {
        /*// 1.19.2 takes tooltips in the button constructor; callers that need
        // one on that version build the button with the tooltip overload.
        *///?}
    }

    public static final class Builder {

        private final Component label;
        private final Button.OnPress onPress;
        private int x;
        private int y;
        private int width = 150;
        private int height = 20;
        private Component tooltip;

        private Builder(Component label, Button.OnPress onPress) {
            this.label = label;
            this.onPress = onPress;
        }

        public Builder bounds(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder tooltip(Component tooltip) {
            this.tooltip = tooltip;
            return this;
        }

        public Button build() {
            //? if >=1.20 {
            Button button = Button.builder(this.label, this.onPress)
                .bounds(this.x, this.y, this.width, this.height)
                .build();
            if (this.tooltip != null) {
                button.setTooltip(Tooltip.create(this.tooltip));
            }
            return button;
            //?} else {
            /*if (this.tooltip == null) {
                return new Button(this.x, this.y, this.width, this.height, this.label, this.onPress);
            }
            Component text = this.tooltip;
            return new Button(this.x, this.y, this.width, this.height, this.label, this.onPress,
                (button, poseStack, mouseX, mouseY) -> {
                    net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
                    if (minecraft.screen != null) {
                        minecraft.screen.renderTooltip(poseStack, text, mouseX, mouseY);
                    }
                });
            *///?}
        }
    }
}
