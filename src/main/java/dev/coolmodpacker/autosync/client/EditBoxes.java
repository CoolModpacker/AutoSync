package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * Placeholder text helper. 1.19.2 predates {@code EditBox.setHint} and only
 * exposes the older string-only suggestion field.
 */
public final class EditBoxes {

    private EditBoxes() {
    }

    public static void hint(EditBox box, Component hint) {
        //? if >=1.20 {
        EditBoxes.hint(box, hint);
        //?} else {
        /*box.setSuggestion(hint.getString());
        *///?}
    }
}
