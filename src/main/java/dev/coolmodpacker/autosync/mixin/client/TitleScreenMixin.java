package dev.coolmodpacker.autosync.mixin.client;

import net.minecraft.client.gui.screens.TitleScreen;
import dev.coolmodpacker.autosync.Constants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public class TitleScreenMixin {

    @Inject(method = "init", at = @At("TAIL"))
    private void autosync$onInit(CallbackInfo ci) {
        Constants.LOGGER.info("Example mixin applied: title screen initialized");
    }
}
