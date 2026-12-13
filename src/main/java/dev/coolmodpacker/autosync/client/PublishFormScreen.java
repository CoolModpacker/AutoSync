package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.PackDefinition;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.PublishForm;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import dev.coolmodpacker.autosync.core.Io;

/**
 * Metadata form for the first publication and for updates. Only the fields
 * required by the community catalogue are shown; manifests, history and the
 * owner key are prepared automatically.
 */
public class PublishFormScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final boolean update;
    private PackDefinition definition;
    private EditBox id;
    private EditBox name;
    private EditBox version;
    private EditBox author;
    private EditBox contact;
    private EditBox description;
    private EditBox license;
    private EditBox icon;
    private EditBox banner;
    private List<String> errors = new ArrayList<>();

    public PublishFormScreen(Screen parent, State state, boolean update) {
        super(Component.literal(update ? "Обновление публикации" : "Новая публикация"));
        this.parent = parent;
        this.state = state;
        this.update = update;
    }

    @Override
    protected void init() {
        if (this.definition == null) {
            this.definition = readDefinition();
        }
        int margin = 20;
        int gap = 6;
        int width = Math.min(210, (this.width - margin * 2 - gap) / 2);
        int left = this.width / 2 - width - gap / 2;
        int right = left + width + gap;
        int y = 38;

        this.id = field(left, y, width, "ID сборки", this.definition.id, 64);
        this.name = field(right, y, width, "Название", this.definition.name, 80);
        y += 24;
        this.version = field(left, y, width, "Версия сборки", this.definition.version == null
            ? "1.0.0" : this.definition.version, 32);
        this.author = field(right, y, width, "Автор", this.definition.author, 80);
        y += 24;
        EditBox contactField = field(left, y, width, "Контакт для восстановления ключа",
            this.definition.contact, 200);
        this.contact = contactField;
        this.license = field(right, y, width, "Лицензия", this.definition.license, 64);
        y += 24;
        this.icon = field(left, y, width, "Иконка, например icon.png", this.definition.icon, 200);
        this.banner = field(right, y, width, "Баннер, например banner.png", this.definition.banner, 200);
        y += 24;
        int fullWidth = width * 2 + gap;
        this.description = field(left, y, fullWidth, "Описание сборки", this.definition.description, 4000);

        if (this.update) {
            this.id.setEditable(false);
            this.contact.setEditable(false);
        }
        if (this.update && (this.definition.id == null || this.definition.id.trim().isEmpty())) {
            this.errors.add("В локальной папке нет pack.json с ID сборки. Обновление невозможно.");
        }

        int bottom = this.height - 28;
        int buttonWidth = Math.min(150, (this.width - 40) / 2);
        addRenderableWidget(Buttons.builder(Component.literal("Далее"), button -> next())
            .bounds(this.width / 2 + 2, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(Component.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - buttonWidth - 2, bottom, buttonWidth, 20).build());
    }

    private EditBox field(int x, int y, int width, String hint, String value, int maxLength) {
        EditBox box = new EditBox(this.font, x, y, width, 20, Component.literal(hint));
        box.setMaxLength(maxLength);
        EditBoxes.hint(box, Component.literal(hint));
        if (value != null) {
            box.setValue(value);
        }
        this.addRenderableWidget(box);
        return box;
    }

    private PackDefinition readDefinition() {
        PackDefinition result = new PackDefinition();
        result.schema = 1;
        try {
            Path path = PlatformHelper.getInstance().getGameDir().resolve("pack.json");
            if (Files.isRegularFile(path)) {
                result = Json.read(Json.object(Io.read(path)),
                    PackDefinition.class);
                result.normalize();
            }
        } catch (Exception ignored) {
            // A broken pack.json is replaced by the form values.
        }
        return result;
    }

    private void next() {
        PublishForm form = new PublishForm();
        form.id = trimmed(this.id);
        form.name = trimmed(this.name);
        form.version = trimmed(this.version);
        form.author = trimmed(this.author);
        form.contact = trimmed(this.contact);
        form.description = trimmed(this.description);
        form.license = trimmed(this.license);
        form.icon = trimmed(this.icon);
        form.banner = trimmed(this.banner);
        if (this.definition.screenshots != null) {
            form.screenshots = new ArrayList<>(this.definition.screenshots);
        }
        if (this.definition.minecraft != null) {
            form.minecraft = new ArrayList<>(this.definition.minecraft);
        }
        if (this.definition.loaders != null) {
            form.loaders = new ArrayList<>(this.definition.loaders);
        }
        this.errors = form.validate();
        if (!this.errors.isEmpty()) {
            return;
        }
        ScreenUtil.setScreen(new PublishSubmitScreen(this, this.parent, this.state, form, this.update));
    }

    private static String trimmed(EditBox box) {
        return box == null ? null : box.getValue().trim();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, this.update ? "ОБНОВЛЕНИЕ ПУБЛИКАЦИИ" : "НОВАЯ ПУБЛИКАЦИЯ",
            this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, this.update
                ? "ID и контакт берутся из pack.json и не меняются"
                : "Контакт нужен только при первой публикации и будет виден в карточке",
            this.width / 2, 27, 0xFFAAAAAA);
        int y = 162;
        if (!this.errors.isEmpty()) {
            for (String error : this.errors) {
                for (String line : UiText.wrap("• " + error, 78)) {
                    if (y > this.height - 42) {
                        return;
                    }
                    graphics.text(this.font, line, 20, y, 0xFFFF7777, false);
                    y += 10;
                }
            }
        } else {
            graphics.text(this.font, "Манифест: manifests/<загрузчик>-<версия игры>.json",
                20, y, 0xFF888888, false);
            graphics.text(this.font, "После «Далее» потребуется пароль ключа владельца и GitHub-токен.",
                20, y + 11, 0xFF888888, false);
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
