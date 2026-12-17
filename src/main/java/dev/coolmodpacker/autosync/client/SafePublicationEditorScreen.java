package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.SafePublication;
import dev.coolmodpacker.autosync.core.publish.SafePublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Editor for a safe publication: metadata plus a list of mods that are all
 * downloadable from Modrinth or CurseForge and have at least 5000 downloads.
 * The owner key and GitHub token are not used here.
 */
public class SafePublicationEditorScreen extends BaseScreen {

    private static final int START_Y = 44;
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
    private SafePublication publication;
    private final List<FieldLabel> labels = new ArrayList<>();
    private EditBox id;
    private EditBox name;
    private EditBox version;
    private EditBox author;
    private EditBox loader;
    private EditBox loaderVersion;
    private EditBox minecraftVersion;
    private EditBox description;
    private List<String> errors = new ArrayList<>();
    private String status = "Заполните поля и добавьте моды. Ключ владельца не нужен.";
    private int statusColor = 0xFFAAAAAA;
    private boolean existing;
    private int fieldsBottom;

    public SafePublicationEditorScreen(Screen parent, State state, SafePublication publication) {
        super(UiText.literal("Публикация"));
        this.parent = parent;
        this.state = state;
        this.publication = publication;
        this.existing = publication != null && validId(publication.id);
    }

    @Override
    protected void init() {
        if (this.publication == null) {
            this.publication = createDefault();
        }
        this.publication.normalize();

        this.labels.clear();
        int margin = 10;
        int gap = 6;
        int totalWidth = Math.max(180, Math.min(360, this.width - margin * 2));
        int x = this.width / 2 - totalWidth / 2;
        int colWidth = Math.max(80, (totalWidth - gap) / 2);
        int right = x + colWidth + gap;

        this.id = field(x, rowY(0), colWidth, "ID публикации", this.publication.id, 64, this.existing);
        this.name = field(right, rowY(0), colWidth, "Название", this.publication.name, 80, false);
        this.version = field(x, rowY(1), colWidth, "Версия", this.publication.version, 32, false);
        this.author = field(right, rowY(1), colWidth, "Автор", this.publication.author, 80, false);
        this.loader = field(x, rowY(2), colWidth, "Загрузчик", this.publication.loader, 40, false);
        this.loaderVersion = field(right, rowY(2), colWidth, "Версия загрузчика",
            this.publication.loaderVersion, 40, false);
        this.minecraftVersion = field(x, rowY(3), colWidth, "Версия Minecraft",
            this.publication.minecraftVersion, 20, false);
        this.description = field(right, rowY(3), colWidth, "Описание",
            this.publication.description, 4000, false);
        this.fieldsBottom = rowY(3) + BOX_HEIGHT;

        int bottom = this.height - 26;
        int backWidth = Math.min(110, Math.max(56, this.font.width("Назад") + 16));
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, backWidth, 20).build());

        int rightSpace = Math.max(150, this.width - 16 - backWidth - 8);
        int actionWidth = Math.max(56, (rightSpace - 8) / 3);
        int actionX = this.width - 8 - (actionWidth * 3 + 8);
        addRenderableWidget(Buttons.builder(UiText.literal(fit(
                "Моды (" + this.publication.modCount() + ")", actionWidth - 8)),
                button -> openMods())
            .tooltip(UiText.literal("Добавить, посмотреть или удалить моды публикации"))
            .bounds(actionX, bottom, actionWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Сохранить", actionWidth - 8)),
                button -> save(false))
            .bounds(actionX + actionWidth + 4, bottom, actionWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Экспорт", actionWidth - 8)),
                button -> save(true))
            .tooltip(UiText.literal("Сохранить и собрать все 4 формата"))
            .bounds(actionX + (actionWidth + 4) * 2, bottom, actionWidth, 20).build());
    }

    private SafePublication createDefault() {
        PlatformHelper platform = PlatformHelper.getInstance();
        SafePublication result = new SafePublication();
        result.id = "";
        result.name = "Моя сборка";
        result.version = "1.0.0";
        result.author = "CoolModpacker";
        result.loader = platform.getPlatformName();
        result.loaderVersion = platform.getLoaderVersion();
        result.minecraftVersion = platform.getMinecraftVersion();
        return result;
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

    private void capture() {
        if (this.publication == null) {
            return;
        }
        this.publication.id = value(this.id);
        this.publication.name = value(this.name);
        this.publication.version = value(this.version);
        this.publication.author = value(this.author);
        this.publication.loader = value(this.loader);
        this.publication.loaderVersion = value(this.loaderVersion);
        this.publication.minecraftVersion = value(this.minecraftVersion);
        this.publication.description = value(this.description);
    }

    private static String value(EditBox box) {
        return box == null ? "" : box.getValue().trim();
    }

    private void openMods() {
        capture();
        ScreenUtil.setScreen(new SafeSelectedModsScreen(this, this.state, this.publication));
    }

    private boolean save(boolean export) {
        capture();
        this.publication.normalize();
        this.errors = this.publication.validate();
        if (!this.errors.isEmpty()) {
            this.status = "Публикация не сохранена: исправьте поля с ошибками.";
            this.statusColor = 0xFF7777;
            this.rebuild();
            return false;
        }
        try {
            SafePublicationStore.save(PlatformHelper.getInstance().getGameDir(), this.publication);
        } catch (Exception exception) {
            this.status = "Не удалось сохранить публикацию: " + message(exception);
            this.statusColor = 0xFF7777;
            this.rebuild();
            return false;
        }
        this.existing = true;
        this.status = "Публикация сохранена: " + this.publication.id;
        this.statusColor = 0x55FF55;
        if (!export) {
            this.rebuild();
            return true;
        }
        if (this.publication.modCount() == 0) {
            this.status = "Сначала добавьте хотя бы один мод, затем повторите экспорт.";
            this.statusColor = 0xFFFF55;
            this.rebuild();
            return false;
        }
        ScreenUtil.setScreen(new ModpackExportScreen(this, this.state, this.publication));
        return true;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, fit("ПУБЛИКАЦИЯ", maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        String subtitle = "Без ключа владельца и PR • моды только с 5000+ загрузок";
        graphics.centeredText(this.font, fit(subtitle, maxWidth),
            this.width / 2, 22, 0xFFAAAAAA);
        for (FieldLabel label : this.labels) {
            int color = label.locked ? 0xFF777777 : 0xFFCCCCCC;
            graphics.text(this.font, fit(label.text, label.width), label.x, label.y, color, false);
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
            return;
        }
        for (String line : UiText.wrap(this.font, this.status, maxWidth)) {
            if (y + 10 > bottom) {
                return;
            }
            graphics.text(this.font, line, 12, y, this.statusColor, false);
            y += 10;
        }
        String hint = "Экспорт собирает архив для друга, .mrpack, CurseForge .zip и MCBBS .zip. "
            + "Ключи и токены в архивы не попадают.";
        for (String line : UiText.wrap(this.font, hint, maxWidth)) {
            if (y + 10 > bottom) {
                return;
            }
            graphics.text(this.font, line, 12, y, 0xFF888888, false);
            y += 10;
        }
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    private static boolean validId(String id) {
        return id != null && id.trim().matches("[a-z0-9][a-z0-9-]{1,63}");
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
    }
}
