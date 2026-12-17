package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Style;

/**
 * Placeholder and masking helpers. 1.19.2 predates {@code EditBox.setHint}
 * and only exposes the older string-only suggestion field.
 */
public final class EditBoxes {

    private EditBoxes() {
    }

    public static void hint(EditBox box, Component hint) {
        //? if >=1.20 {
        box.setHint(hint);
        //?} else {
        /*box.setSuggestion(hint.getString());
        *///?}
    }

    /**
     * Masks a password or token field while keeping the real value intact
     * and preserving cursor positions by rendering one asterisk per character.
     */
    public static void mask(EditBox box) {
        if (box == null) {
            return;
        }
        box.setFormatter((value, cursor) -> {
            int length = value == null ? 0 : value.length();
            StringBuilder stars = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                stars.append('*');
            }
            return FormattedCharSequence.forward(stars.toString(), Style.EMPTY);
        });
    }
}
