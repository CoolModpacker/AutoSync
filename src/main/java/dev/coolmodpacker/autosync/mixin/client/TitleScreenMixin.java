package dev.coolmodpacker.autosync.mixin.client;

import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.client.AutoSyncClient;
import net.minecraft.client.gui.components.Button;
//? if >=1.21.1 {
import net.minecraft.client.gui.components.SpriteIconButton;
//?} else {
/*import net.minecraft.client.gui.components.ImageButton;
*///?}
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
//? if >=26.1 {
import net.minecraft.resources.Identifier;
//?} else {
/*import net.minecraft.resources.ResourceLocation;
*///?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {

    private TitleScreenMixin() {
        super(Component.empty());
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void autosync$onInit(CallbackInfo callback) {
        int x = this.width / 2 + 102;
        int y = this.height / 4 + 72;
        if (this.width < 344) {
            x = 2;
            y = this.height - 22;
        }
        Button button;
        //? if >=26.1 {
        button = SpriteIconButton.builder(
                Component.literal("AutoSync"),
                pressed -> AutoSyncClient.open(this),
                true)
            .size(20, 20)
            .sprite(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "upd"), 16, 16)
            .build();
        //?} else if >=1.21.1 {
        /*button = SpriteIconButton.builder(
                Component.literal("AutoSync"),
                pressed -> AutoSyncClient.open(this),
                true)
            .size(20, 20)
            .sprite(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "upd"), 16, 16)
            .build();
        *///?} else {
        /*button = new ImageButton(x, y, 20, 20, 0, 0, 20,
            new ResourceLocation(Constants.MOD_ID, "textures/gui/upd_button.png"),
            20, 40,
            pressed -> AutoSyncClient.open(this),
            Component.literal("Проверить обновления"));
        *///?}
        button.setPosition(x, y);
        button.setTooltip(Tooltip.create(Component.literal("Проверить обновления AutoSync и сборки")));
        this.addRenderableWidget(button);
        AutoSyncClient.maybePromptFirstRun(this);
        Constants.LOGGER.debug("Кнопка AutoSync добавлена в главное меню");
    }
}
