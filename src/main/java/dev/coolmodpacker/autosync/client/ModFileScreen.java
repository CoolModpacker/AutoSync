package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModFileService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Actions for a single jar file: disable, enable, rename, remove.
 */
public class ModFileScreen extends BaseScreen {

    private final Screen listParent;
    private final State state;
    private final String name;
    private EditBox nameBox;
    private String status;

    public ModFileScreen(Screen listParent, State state, String name) {
        super(UiText.literal("Файл мода"));
        this.listParent = listParent;
        this.state = state;
        this.name = name;
    }

    @Override
    protected void init() {
        int width = Math.min(320, this.width - 40);
        int x = this.width / 2 - width / 2;
        this.nameBox = new EditBox(this.font, x, 62, width, 20, UiText.literal("Имя файла"));
        this.nameBox.setMaxLength(180);
        this.nameBox.setValue(this.name);
        this.addRenderableWidget(this.nameBox);

        int buttonWidth = Math.min(220, this.width - 40);
        int buttonX = this.width / 2 - buttonWidth / 2;
        Button save = Buttons.builder(UiText.literal("Сохранить имя"), button -> rename())
            .bounds(buttonX, 88, buttonWidth, 20).build();
        save.active = !this.name.isEmpty();
        this.addRenderableWidget(save);

        boolean disabled = ModFileService.isDisabled(this.name);
        Button toggle = Buttons.builder(UiText.literal(disabled ? "Включить" : "Отключить"),
            button -> toggle(disabled))
            .bounds(buttonX, 114, buttonWidth, 20).build();
        toggle.active = !this.name.isEmpty();
        this.addRenderableWidget(toggle);

        Button remove = Buttons.builder(UiText.literal("Удалить"), button -> confirmRemove())
            .bounds(buttonX, 140, buttonWidth, 20).build();
        remove.active = !this.name.isEmpty();
        this.addRenderableWidget(remove);

        Button back = Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(new ModManageScreen(this.listParent, this.state)))
            .bounds(buttonX, this.height - 28, buttonWidth, 20).build();
        this.addRenderableWidget(back);
    }

    private void rename() {
        if (this.nameBox == null) {
            return;
        }
        String value = this.nameBox.getValue();
        try {
            String renamed = ModFileService.rename(PlatformHelper.getInstance().getGameDir(),
                this.name, value);
            if (renamed.equals(this.name)) {
                this.status = "Имя не изменилось";
                this.rebuild();
            } else {
                ScreenUtil.setScreen(new ModManageScreen(this.listParent, this.state,
                    "Файл переименован: " + renamed));
            }
        } catch (Exception exception) {
            this.status = "Ошибка: " + message(exception);
            this.rebuild();
        }
    }

    private void toggle(boolean disabled) {
        try {
            Path gameDir = PlatformHelper.getInstance().getGameDir();
            String changed = disabled
                ? ModFileService.enable(gameDir, this.name)
                : ModFileService.disable(gameDir, this.name);
            ScreenUtil.setScreen(new ModManageScreen(this.listParent, this.state,
                (disabled ? "Файл включён: " : "Файл отключён: ") + changed));
        } catch (Exception exception) {
            this.status = "Ошибка: " + message(exception);
            this.rebuild();
        }
    }

    private void confirmRemove() {
        List<String> lines = new ArrayList<>();
        lines.add("Файл: " + this.name);
        lines.add("Файл будет перемещён в autosync/removed.");
        lines.add("Вернуть его можно вручную из этой папки.");
        lines.add("При обновлении сборки мод может установиться заново.");
        ScreenUtil.setScreen(new ConfirmScreen(this, "Удаление файла", lines,
            "Удалить", "Назад",
            () -> remove(),
            () -> ScreenUtil.setScreen(this)));
    }

    private void remove() {
        try {
            Path gameDir = PlatformHelper.getInstance().getGameDir();
            ModFileService.remove(gameDir, this.state, this.name);
            ScreenUtil.setScreen(new ModManageScreen(this.listParent, this.state,
                "Файл перемещён в autosync/removed"));
        } catch (Exception exception) {
            this.status = "Ошибка: " + message(exception);
            this.rebuild();
        }
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Файл мода", this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(20, this.width / 6 - 4);
        graphics.centeredText(this.font, UiText.shortText(this.name, maxChars),
            this.width / 2, 30, 0xDDDDDD);
        boolean disabled = ModFileService.isDisabled(this.name);
        graphics.centeredText(this.font,
            disabled ? "Состояние: отключён" : "Состояние: включён",
            this.width / 2, 44, disabled ? 0xFFAA55 : 0x55FF55);
        if (this.status != null) {
            graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
                this.width / 2, this.height - 66,
                this.status.startsWith("Ошибка") ? 0xFF5555 : 0x55FF55);
        }
        graphics.centeredText(this.font,
            UiText.shortText("Отключённый файл получает расширение .disabled и не загружается игрой",
                maxChars),
            this.width / 2, this.height - 48, 0xFF777777);
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(new ModManageScreen(this.listParent, this.state));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
