package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.core.publish.PublishForm;
import dev.coolmodpacker.autosync.core.publish.PublishService;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Confirms a custom publication: owner-key password and GitHub token. Token
 * verification and saving happen in {@link PublishProgressScreen} only after
 * login succeeds; this screen never changes pack files and has no Export
 * button. Password and token fields are masked.
 */
public class PublishSubmitScreen extends BaseScreen {

    private static final int START_Y = 44;
    private static final int ROW_HEIGHT = 29;
    private static final int BOX_HEIGHT = 18;

    private static final class Label {
        final String text;
        final int x;
        final int y;
        final int width;

        Label(String text, int x, int y, int width) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.width = width;
        }
    }

    private final PublishFormScreen parent;
    private final Screen returnScreen;
    private final State state;
    private final PublishForm form;
    private final boolean update;
    private final String initialToken;
    private final List<String> initialErrors;
    private final List<Label> labels = new ArrayList<>();
    private EditBox password;
    private EditBox repeat;
    private EditBox token;
    private List<String> errors = new ArrayList<>();
    private String tokenReadError;
    private String notice;
    private boolean diskTokenPresent;
    private int fieldsBottom;

    public PublishSubmitScreen(PublishFormScreen parent, Screen returnScreen, State state,
                               PublishForm form, boolean update) {
        this(parent, returnScreen, state, form, update, null, null);
    }

    public PublishSubmitScreen(PublishFormScreen parent, Screen returnScreen, State state,
                               PublishForm form, boolean update, String initialToken,
                               List<String> initialErrors) {
        super(UiText.literal("Кастомная публикация"));
        this.parent = parent;
        this.returnScreen = returnScreen;
        this.state = state;
        this.form = form;
        this.update = update;
        this.initialToken = initialToken;
        this.initialErrors = initialErrors == null ? null : new ArrayList<>(initialErrors);
    }

    @Override
    protected void init() {
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        this.labels.clear();
        this.errors = this.initialErrors == null ? new ArrayList<>() : new ArrayList<>(this.initialErrors);

        int totalWidth = Math.max(160, Math.min(330, this.width - 20));
        int x = this.width / 2 - totalWidth / 2;

        this.tokenReadError = null;
        String saved = null;
        try {
            saved = PublicationStore.loadToken(gameDir);
        } catch (Exception exception) {
            this.tokenReadError = "Не удалось прочитать сохранённый GitHub token: " + message(exception)
                + ". Файл autosync/github.token не удалось прочитать; введите токен вручную или удалите файл.";
        }
        this.diskTokenPresent = saved != null && !saved.trim().isEmpty();

        this.password = field(x, row(0), totalWidth,
            this.update ? "Пароль ключа владельца" : "Новый пароль ключа", 128);
        EditBoxes.mask(this.password);
        int rowIndex = 1;
        if (!this.update) {
            this.repeat = field(x, row(rowIndex), totalWidth, "Повтор пароля", 128);
            EditBoxes.mask(this.repeat);
            rowIndex++;
        }
        this.token = field(x, row(rowIndex), totalWidth,
            "GitHub token (нужен для «Опубликовать»)", 255);
        EditBoxes.mask(this.token);
        if (this.initialToken != null && !this.initialToken.trim().isEmpty()) {
            this.token.setValue(this.initialToken.trim());
        } else if (saved != null && !saved.trim().isEmpty()) {
            this.token.setValue(saved.trim());
        }
        this.fieldsBottom = row(rowIndex) + BOX_HEIGHT;

        int gap = 4;
        int buttonWidth = Math.max(48, (this.width - 16 - gap * 2) / 3);
        int bottom = this.height - 26;
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", buttonWidth - 6)),
            button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Забыть токен", buttonWidth - 6)),
            button -> forgetToken(gameDir))
            .tooltip(UiText.literal("Удалить сохранённый github.token с диска и очистить поле"))
            .bounds(8 + buttonWidth + gap, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Опубликовать", buttonWidth - 6)),
            button -> submit())
            .tooltip(UiText.literal("Проверить токен, затем отправить pull request в CommunityPacks"))
            .bounds(8 + (buttonWidth + gap) * 2, bottom, buttonWidth, 20).build());
    }

    private int row(int index) {
        return START_Y + index * ROW_HEIGHT;
    }

    private EditBox field(int x, int y, int width, String label, int maxLength) {
        this.labels.add(new Label(label, x, y - 9, width));
        EditBox box = new EditBox(this.font, x, y, width, BOX_HEIGHT, UiText.literal(label));
        box.setMaxLength(maxLength);
        this.addRenderableWidget(box);
        return box;
    }

    private void forgetToken(Path gameDir) {
        this.token.setValue("");
        try {
            PublicationStore.clearToken(gameDir);
            this.diskTokenPresent = false;
            this.tokenReadError = null;
            this.notice = "Сохранённый github.token удалён с диска, поле очищено.";
        } catch (Exception exception) {
            this.errors.add("Не удалось удалить github.token: " + message(exception));
        }
    }

    private void submit() {
        List<String> problems = new ArrayList<>();
        String pass = this.password.getValue();
        String tokenValue = this.token.getValue().trim();
        if (pass.length() < 8) {
            problems.add("Пароль ключа должен содержать не менее 8 символов.");
        }
        if (!this.update && !pass.equals(this.repeat.getValue())) {
            problems.add("Пароли не совпадают.");
        }
        if (tokenValue.isEmpty()) {
            problems.add("Введите GitHub token. Без него нельзя открыть PR.");
        }
        this.errors = problems;
        if (!problems.isEmpty()) {
            return;
        }
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        ScreenUtil.setScreen(new PublishProgressScreen(this.parent, this.returnScreen, gameDir,
            this.state, this.form, this.update, pass.toCharArray(), tokenValue));
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, UiText.fit(this.font, "КАСТОМНАЯ ПУБЛИКАЦИЯ", maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        String subtitle = safe(this.form.name) + " • " + safe(this.form.version);
        graphics.centeredText(this.font, UiText.fit(this.font, subtitle, maxWidth),
            this.width / 2, 22, 0xFFE0E0E0);
        for (Label label : this.labels) {
            graphics.text(this.font, UiText.fit(this.font, label.text, label.width),
                label.x, label.y, 0xFFCCCCCC, false);
        }

        int y = this.fieldsBottom + 8;
        int bottom = this.height - 32;
        y = drawWrapped(graphics, "PR откроется в " + PublishService.COMMUNITY_REPO
            + " (main). Нужны права: classic public_repo или fine-grained Contents и Pull requests "
            + "для CommunityPacks.", y, bottom, maxWidth, 0xFFAAAAAA);
        if (this.tokenReadError != null) {
            y = drawWrapped(graphics, this.tokenReadError, y, bottom, maxWidth, 0xFF7777);
        }
        if (this.diskTokenPresent) {
            y = drawWrapped(graphics, "На диске сохранён github.token (autosync/github.token) в открытом "
                + "виде. Нажмите «Забыть токен», если он больше не нужен.", y, bottom, maxWidth, 0xFFFF55);
        }
        if (this.notice != null) {
            y = drawWrapped(graphics, this.notice, y, bottom, maxWidth, 0x55FF55);
        }
        for (String error : this.errors) {
            y = drawWrapped(graphics, "• " + error, y, bottom, maxWidth, 0xFF7777);
        }
    }

    private int drawWrapped(UiGraphics graphics, String text, int y, int bottom, int maxWidth,
                            int color) {
        for (String line : UiText.wrap(this.font, text, maxWidth)) {
            if (y + 10 > bottom) {
                return y;
            }
            graphics.text(this.font, line, 12, y, color, false);
            y += 10;
        }
        return y;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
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
