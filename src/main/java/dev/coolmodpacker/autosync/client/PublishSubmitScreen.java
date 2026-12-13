package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.PublishForm;
import dev.coolmodpacker.autosync.core.publish.PublishService;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Confirms the publication: the owner-key password, the GitHub token and the
 * final transport check. Nothing is uploaded until «Опубликовать» is pressed.
 */
public class PublishSubmitScreen extends BaseScreen {

    private final PublishFormScreen parent;
    private final Screen returnScreen;
    private final State state;
    private final PublishForm form;
    private final boolean update;
    private EditBox password;
    private EditBox repeat;
    private EditBox token;
    private List<String> errors = new ArrayList<>();

    public PublishSubmitScreen(PublishFormScreen parent, Screen returnScreen, State state,
                               PublishForm form, boolean update) {
        super(Component.literal("Отправка публикации"));
        this.parent = parent;
        this.returnScreen = returnScreen;
        this.state = state;
        this.form = form;
        this.update = update;
    }

    @Override
    protected void init() {
        int margin = 20;
        int width = Math.min(320, this.width - margin * 2);
        int x = this.width / 2 - width / 2;
        int y = 44;

        this.password = new EditBox(this.font, x, y, width, 20,
            Component.literal(update ? "Пароль ключа владельца" : "Новый пароль ключа"));
        this.password.setMaxLength(128);
        EditBoxes.hint(this.password, Component.literal(update
            ? "Пароль от autosync-owner.key"
            : "Пароль ключа, не менее 8 символов"));
        this.addRenderableWidget(this.password);

        y += 24;
        if (!this.update) {
            this.repeat = new EditBox(this.font, x, y, width, 20, Component.literal("Повтор пароля"));
            this.repeat.setMaxLength(128);
            EditBoxes.hint(this.repeat, Component.literal("Повторите пароль ключа"));
            this.addRenderableWidget(this.repeat);
            y += 24;
        }

        this.token = new EditBox(this.font, x, y, width, 20, Component.literal("GitHub token"));
        this.token.setMaxLength(255);
        EditBoxes.hint(this.token, Component.literal("GitHub token с правом repo (classic)"));
        String saved = PublicationStore.loadToken(PlatformHelper.getInstance().getGameDir());
        if (saved != null && !saved.trim().isEmpty()) {
            this.token.setValue(saved);
        }
        this.addRenderableWidget(this.token);

        y += 34;
        int buttonWidth = Math.min(150, (this.width - 40) / 2);
        addRenderableWidget(Buttons.builder(Component.literal("Опубликовать"), button -> submit())
            .bounds(this.width / 2 + 2, this.height - 28, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(Component.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - buttonWidth - 2, this.height - 28, buttonWidth, 20).build());
    }

    private void submit() {
        this.errors = new ArrayList<>();
        String pass = this.password.getValue();
        String tokenValue = this.token.getValue().trim();
        if (pass.length() < 8) {
            this.errors.add("Пароль ключа должен содержать не менее 8 символов.");
        }
        if (!this.update && !pass.equals(this.repeat.getValue())) {
            this.errors.add("Пароли не совпадают.");
        }
        if (tokenValue.trim().isEmpty()) {
            this.errors.add("Введите GitHub token. Без него нельзя открыть PR.");
        }
        if (!this.errors.isEmpty()) {
            return;
        }
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        try {
            PublicationStore.saveToken(gameDir, tokenValue);
        } catch (Exception exception) {
            this.errors.add("Не удалось сохранить токен: " + message(exception));
            return;
        }
        ScreenUtil.setScreen(new PublishProgressScreen(this.returnScreen, gameDir, this.state, this.form,
            this.update, pass.toCharArray(), tokenValue));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "ОТПРАВКА ПУБЛИКАЦИИ", this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, this.form.name + " • " + this.form.version,
            this.width / 2, 27, 0xFFE0E0E0);
        graphics.text(this.font, "ID: " + UiText.shortText(this.form.id, 70), 20, 34, 0xFFAAAAAA, false);
        graphics.text(this.font, "Контакт: " + UiText.shortText(this.form.contact, 70),
            20, 152, 0xFFAAAAAA, false);
        graphics.text(this.font, "PR будет открыт в " + PublishService.COMMUNITY_REPO + " (main).",
            20, 166, 0xFFAAAAAA, false);
        graphics.text(this.font, "Токен хранится локально в autosync/github.token с правами только владельца.",
            20, 178, 0xFF777777, false);
        graphics.text(this.font, "Пароль ключа не сохраняется и не отправляется.",
            20, 190, 0xFF777777, false);
        int y = 206;
        for (String error : this.errors) {
            for (String line : UiText.wrap("• " + error, 82)) {
                if (y > this.height - 40) {
                    return;
                }
                graphics.text(this.font, line, 20, y, 0xFFFF7777, false);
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

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
