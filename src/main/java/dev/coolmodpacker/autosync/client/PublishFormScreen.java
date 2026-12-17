package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.Io;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.PackDefinition;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.PublishForm;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Metadata form for the first publication and for updates. Values are kept
 * in a draft so returning from the confirmation step never loses input;
 * every field has a permanent label above it and locked fields are visibly
 * greyed out.
 */
public class PublishFormScreen extends BaseScreen {

    private static final int START_Y = 40;
    private static final int ROW_HEIGHT = 27;
    private static final int BOX_HEIGHT = 18;

    private static final class FieldLabel {
        final String text;
        final int x;
        final int y;
        final int width;
        final boolean locked;

        FieldLabel(String text, int x, int y, int width, boolean locked) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.width = width;
            this.locked = locked;
        }
    }

    private final Screen parent;
    private final State state;
    private final boolean update;
    private final List<FieldLabel> labels = new ArrayList<>();
    private PackDefinition definition;
    private PublishForm draft;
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
    private int fieldsBottom;

    public PublishFormScreen(Screen parent, State state, boolean update) {
        super(UiText.literal(update ? "Обновление кастомной публикации" : "Кастомная публикация"));
        this.parent = parent;
        this.state = state;
        this.update = update;
    }

    @Override
    protected void init() {
        if (this.definition == null) {
            this.definition = readDefinition();
        }
        if (this.draft == null) {
            this.draft = draftFrom(this.definition);
        }
        this.labels.clear();
        int margin = 10;
        int gap = 6;
        int totalWidth = Math.max(180, Math.min(360, this.width - margin * 2));
        int x = this.width / 2 - totalWidth / 2;
        int colWidth = Math.max(80, (totalWidth - gap) / 2);
        int right = x + colWidth + gap;

        this.id = field(x, rowY(0), colWidth, "ID сборки", this.draft.id, 64, this.update);
        this.name = field(right, rowY(0), colWidth, "Название", this.draft.name, 80, false);
        this.version = field(x, rowY(1), colWidth, "Версия сборки", this.draft.version, 32, false);
        this.author = field(right, rowY(1), colWidth, "Автор", this.draft.author, 80, false);
        this.contact = field(x, rowY(2), colWidth, "Контакт для восстановления ключа",
            this.draft.contact, 200, this.update);
        this.license = field(right, rowY(2), colWidth, "Лицензия", this.draft.license, 64, false);
        this.icon = field(x, rowY(3), colWidth, "Иконка, например icon.png",
            this.draft.icon, 200, false);
        this.banner = field(right, rowY(3), colWidth, "Баннер, например banner.png",
            this.draft.banner, 200, false);
        int fullWidth = colWidth * 2 + gap;
        this.description = field(x, rowY(4), fullWidth, "Описание сборки",
            this.draft.description, 4000, false);
        this.fieldsBottom = rowY(4) + BOX_HEIGHT;

        if (this.update && (this.definition.id == null || this.definition.id.trim().isEmpty())) {
            this.errors = new ArrayList<>();
            this.errors.add("В локальной папке нет pack.json с ID сборки. Обновление невозможно.");
        }

        int bottom = this.height - 26;
        int backWidth = Math.min(130, Math.max(56, this.font.width("Назад") + 16));
        int nextWidth = Math.min(130, Math.max(56, this.font.width("Далее") + 16));
        addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, backWidth, 20).build());
        addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Далее", nextWidth - 8)),
                button -> next())
            .bounds(this.width - 8 - nextWidth, bottom, nextWidth, 20).build());
    }

    private int rowY(int row) {
        return START_Y + row * ROW_HEIGHT;
    }

    private EditBox field(int x, int y, int width, String label, String value, int maxLength,
                          boolean locked) {
        this.labels.add(new FieldLabel(locked ? label + " (заблокировано)" : label,
            x, y - 9, width, locked));
        EditBox box = new EditBox(this.font, x, y, width, BOX_HEIGHT, UiText.literal(label));
        box.setMaxLength(maxLength);
        if (locked) {
            box.setEditable(false);
            box.setTextColor(0xFF777777);
        }
        if (value != null) {
            box.setValue(value);
        }
        this.addRenderableWidget(box);
        return box;
    }

    private PublishForm draftFrom(PackDefinition definition) {
        PublishForm form = new PublishForm();
        form.id = safe(definition.id);
        form.name = safe(definition.name);
        form.version = definition.version == null || definition.version.trim().isEmpty()
            ? "1.0.0" : definition.version.trim();
        form.author = safe(definition.author);
        form.contact = safe(definition.contact);
        form.description = safe(definition.description);
        form.license = safe(definition.license);
        form.icon = safe(definition.icon);
        form.banner = safe(definition.banner);
        if (definition.screenshots != null) {
            form.screenshots = new ArrayList<>(definition.screenshots);
        }
        if (definition.minecraft != null) {
            form.minecraft = new ArrayList<>(definition.minecraft);
        }
        if (definition.loaders != null) {
            form.loaders = new ArrayList<>(definition.loaders);
        }
        return form;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private PackDefinition readDefinition() {
        PackDefinition result = new PackDefinition();
        result.schema = 1;
        try {
            Path path = PlatformHelper.getInstance().getGameDir().resolve("pack.json");
            if (Files.isRegularFile(path)) {
                result = Json.read(Json.object(Io.read(path)), PackDefinition.class);
                result.normalize();
            }
        } catch (Exception ignored) {
            // A broken pack.json is replaced by the form values.
        }
        return result;
    }

    private void captureDraft() {
        if (this.draft == null) {
            this.draft = new PublishForm();
        }
        this.draft.id = trimmed(this.id);
        this.draft.name = trimmed(this.name);
        this.draft.version = trimmed(this.version);
        this.draft.author = trimmed(this.author);
        this.draft.contact = trimmed(this.contact);
        this.draft.description = trimmed(this.description);
        this.draft.license = trimmed(this.license);
        this.draft.icon = trimmed(this.icon);
        this.draft.banner = trimmed(this.banner);
    }

    private void next() {
        captureDraft();
        this.errors = this.draft.validate();
        if (this.update && (this.definition.id == null || this.definition.id.trim().isEmpty())) {
            this.errors.add(0, "В локальной папке нет pack.json с ID сборки. Обновление невозможно.");
        }
        if (!this.errors.isEmpty()) {
            return;
        }
        ScreenUtil.setScreen(new PublishSubmitScreen(this, this.parent, this.state, this.draft, this.update));
    }

    private static String trimmed(EditBox box) {
        return box == null ? "" : box.getValue().trim();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        String title = this.update ? "ОБНОВЛЕНИЕ КАСТОМНОЙ ПУБЛИКАЦИИ" : "КАСТОМНАЯ ПУБЛИКАЦИЯ";
        graphics.centeredText(this.font, UiText.fit(this.font, title, maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        String subtitle = this.update
            ? "ID и контакт берутся из pack.json и не меняются • поля с серой подписью заблокированы"
            : "Контакт нужен для восстановления ключа; поля можно изменить до публикации";
        graphics.centeredText(this.font, UiText.fit(this.font, subtitle, maxWidth),
            this.width / 2, 22, 0xFFAAAAAA);

        for (FieldLabel label : this.labels) {
            int color = label.locked ? 0xFF777777 : 0xFFCCCCCC;
            graphics.text(this.font, UiText.fit(this.font, label.text, label.width),
                label.x, label.y, color, false);
        }

        int y = this.fieldsBottom + 8;
        int bottom = this.height - 32;
        if (!this.errors.isEmpty()) {
            for (String error : this.errors) {
                for (String line : UiText.wrap(this.font, "• " + error, maxWidth)) {
                    if (y + 10 > bottom) {
                        return;
                    }
                    graphics.text(this.font, line, 12, y, 0xFFFF7777, false);
                    y += 10;
                }
            }
        } else {
            String first = "Манифест: manifests/<загрузчик>-<версия игры>.json";
            String second = this.update
                ? "После «Далее» потребуется пароль владельца и GitHub-токен для PR."
                : "После «Далее» потребуется новый пароль ключа владельца и GitHub-токен для PR.";
            for (String line : UiText.wrap(this.font, first, maxWidth)) {
                if (y + 10 > bottom) {
                    return;
                }
                graphics.text(this.font, line, 12, y, 0xFF888888, false);
                y += 10;
            }
            for (String line : UiText.wrap(this.font, second, maxWidth)) {
                if (y + 10 > bottom) {
                    return;
                }
                graphics.text(this.font, line, 12, y, 0xFF888888, false);
                y += 10;
            }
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
