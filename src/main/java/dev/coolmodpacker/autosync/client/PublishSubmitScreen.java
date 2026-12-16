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
 * Confirms the publication: the owner-key password, the optional GitHub token
 * and the final transport check. «Экспорт» prepares local files without a
 * token; «Опубликовать» uses the token only to send the pull request.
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
        super(UiText.literal("Публикация"));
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
            UiText.literal(update ? "Пароль ключа владельца" : "Новый пароль ключа"));
        this.password.setMaxLength(128);
        EditBoxes.hint(this.password, UiText.literal(update
            ? "Пароль от autosync-owner.key"
            : "Пароль ключа, не менее 8 символов"));
        this.addRenderableWidget(this.password);

        y += 24;
        if (!this.update) {
            this.repeat = new EditBox(this.font, x, y, width, 20, UiText.literal("Повтор пароля"));
            this.repeat.setMaxLength(128);
            EditBoxes.hint(this.repeat, UiText.literal("Повторите пароль ключа"));
            this.addRenderableWidget(this.repeat);
            y += 24;
        }

        this.token = new EditBox(this.font, x, y, width, 20, UiText.literal("GitHub token"));
        this.token.setMaxLength(255);
        EditBoxes.hint(this.token, UiText.literal("Только для PR: classic public_repo или fine-grained CommunityPacks"));
        String saved = PublicationStore.loadToken(PlatformHelper.getInstance().getGameDir());
        if (saved != null && !saved.trim().isEmpty()) {
            this.token.setValue(saved);
        }
        this.addRenderableWidget(this.token);

        y += 34;
        int gap = 4;
        int buttonWidth = Math.min(140, (this.width - 40 - gap * 2) / 3);
        int total = buttonWidth * 3 + gap * 2;
        int left = this.width / 2 - total / 2;
        int bottom = this.height - 28;
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Экспорт"), button -> submit(true))
            .tooltip(UiText.literal("Сохранить модпак для ручной публикации без токена"))
            .bounds(left + buttonWidth + gap, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Опубликовать"), button -> submit(false))
            .tooltip(UiText.literal("Отправить pull request, нужен GitHub token"))
            .bounds(left + (buttonWidth + gap) * 2, bottom, buttonWidth, 20).build());
    }

    private void submit(boolean exportOnly) {
        this.errors = new ArrayList<>();
        String pass = this.password.getValue();
        String tokenValue = this.token.getValue().trim();
        if (pass.length() < 8) {
            this.errors.add("Пароль ключа должен содержать не менее 8 символов.");
        }
        if (!this.update && !pass.equals(this.repeat.getValue())) {
            this.errors.add("Пароли не совпадают.");
        }
        if (!exportOnly && tokenValue.trim().isEmpty()) {
            this.errors.add("Введите GitHub token. Без него нельзя открыть PR.");
        }
        if (!this.errors.isEmpty()) {
            return;
        }
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        if (!exportOnly) {
            try {
                PublicationStore.saveToken(gameDir, tokenValue);
            } catch (Exception exception) {
                this.errors.add("Не удалось сохранить токен: " + message(exception));
                return;
            }
        }
        ScreenUtil.setScreen(new PublishProgressScreen(this.returnScreen, gameDir, this.state, this.form,
            this.update, pass.toCharArray(), exportOnly ? null : tokenValue, exportOnly));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "ПУБЛИКАЦИЯ", this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, this.form.name + " • " + this.form.version,
            this.width / 2, 27, 0xFFE0E0E0);
        graphics.text(this.font, "ID: " + UiText.shortText(this.form.id, 70), 20, 34, 0xFFAAAAAA, false);
        graphics.text(this.font, "Контакт: " + UiText.shortText(this.form.contact, 70),
            20, 148, 0xFFAAAAAA, false);
        graphics.text(this.font, "PR будет открыт в " + PublishService.COMMUNITY_REPO + " (main).",
            20, 160, 0xFFAAAAAA, false);
        graphics.text(this.font, "Токен нужен только для «Опубликовать». «Экспорт» работает без токена.",
            20, 172, 0xFF777777, false);
        graphics.text(this.font, "Fine-grained: CommunityPacks, Contents и Pull requests. Classic: public_repo.",
            20, 184, 0xFF777777, false);
        int y = 196;
        for (String error : this.errors) {
            for (String line : UiText.wrap("• " + error, 82)) {
                if (y > this.height - 42) {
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
