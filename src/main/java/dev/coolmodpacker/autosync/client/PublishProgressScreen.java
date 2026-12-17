package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.GitHubPublishService;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.core.publish.PublicationTransaction;
import dev.coolmodpacker.autosync.core.publish.PublishForm;
import dev.coolmodpacker.autosync.core.publish.PublishService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Runs a custom publication in the background. The GitHub token is verified
 * before any pack file is touched, the token is saved only after a successful
 * login, and a failed pull request rolls back every modified pack file and
 * returns to the confirmation screen with the form and masked token intact.
 */
public class PublishProgressScreen extends BaseScreen {

    private final PublishFormScreen formParent;
    private final Screen returnScreen;
    private final Path gameDir;
    private final State state;
    private final PublishForm form;
    private final boolean update;
    private final char[] password;
    private final String token;

    private volatile String message = "Подготовка...";
    private volatile long done;
    private volatile long total = -1;
    private volatile boolean started;
    private volatile boolean finished;

    public PublishProgressScreen(PublishFormScreen formParent, Screen returnScreen, Path gameDir,
                                 State state, PublishForm form, boolean update, char[] password,
                                 String token) {
        super(UiText.literal("Кастомная публикация"));
        this.formParent = formParent;
        this.returnScreen = returnScreen;
        this.gameDir = gameDir;
        this.state = state;
        this.form = form;
        this.update = update;
        this.password = password;
        this.token = token;
    }

    @Override
    protected void init() {
        if (this.started) {
            return;
        }
        this.started = true;
        Thread thread = new Thread(this::run, "AutoSync-publish");
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        List<String> successLines = new ArrayList<>();
        List<String> errorLines = new ArrayList<>();
        boolean success = false;
        PublicationTransaction transaction = null;
        boolean rolledBack = false;
        try {
            setMessage("Проверка GitHub-токена (ожидание до 30 секунд)...");
            String login;
            try {
                login = GitHubPublishService.login(this.token);
            } catch (Exception exception) {
                throw new IOException("Проверка GitHub-токена не пройдена: " + message(exception)
                    + " Файлы сборки не изменялись.");
            }
            try {
                PublicationStore.saveToken(this.gameDir, this.token);
            } catch (Exception exception) {
                throw new IOException("Токен принят GitHub, но не удалось сохранить его в autosync/github.token: "
                    + message(exception) + " Файлы сборки не изменялись.");
            }
            try {
                transaction = PublicationTransaction.begin(this.gameDir);
                setMessage("Сохранение снимка и сборка пакета...");
                PublishService.Publication publication = this.update
                    ? PublishService.updatePublication(this.gameDir, this.form, this.state,
                        dev.coolmodpacker.autosync.platform.PlatformHelper.getInstance(), this.password)
                    : PublishService.firstPublication(this.gameDir, this.form, this.state,
                        dev.coolmodpacker.autosync.platform.PlatformHelper.getInstance(), this.password);
                setMessage("Отправка файлов в GitHub (ожидание ответа до 60 секунд)...");
                String title = (this.update ? "Обновление " : "Новая сборка ") + this.form.name
                    + " " + this.form.version;
                String body = pullRequestBody(publication);
                GitHubPublishService.Result result = GitHubPublishService.publish(this.token, login,
                    publication, title, body, new GitHubPublishService.Progress() {
                        @Override
                        public void update(String text, int current) {
                            setMessage(text);
                            PublishProgressScreen.this.done = current;
                        }

                        @Override
                        public void total(int maximum) {
                            PublishProgressScreen.this.total = maximum;
                        }
                    });
                PublicationStore.Record record = new PublicationStore.Record();
                record.type = PublicationStore.TYPE_CUSTOM;
                record.packId = this.form.id;
                record.name = this.form.name;
                record.version = this.form.version;
                record.prUrl = result.url;
                record.prNumber = result.number;
                record.branch = result.branch;
                record.status = "open";
                PublicationStore.add(this.gameDir, record);
                transaction.commit();
                transaction = null;
                success = true;
                successLines.add("PR #" + result.number + " открыт.");
                successLines.add(result.url);
                successLines.add("Проверка и модерация выполняются вручную.");
                successLines.add("Escrow-файл будет перенесён модератором в PackKeys.");
                if (result.login != null && !result.login.trim().isEmpty()) {
                    successLines.add("Отправлено от GitHub-аккаунта: " + result.login);
                }
            } catch (Exception exception) {
                if (transaction != null) {
                    transaction.rollback();
                    transaction = null;
                    rolledBack = true;
                }
                throw exception;
            }
        } catch (Exception exception) {
            errorLines.add("Публикация не выполнена: " + message(exception));
            if (rolledBack) {
                errorLines.add("Изменения в файлах сборки откачены; форма и введённый токен сохранены.");
            } else {
                errorLines.add("Форма и введённый токен сохранены; пароль нужно ввести заново.");
            }
        } finally {
            Arrays.fill(this.password, '\0');
            this.finished = true;
        }
        final List<String> finalSuccess = successLines;
        final List<String> finalErrors = errorLines;
        final boolean ok = success;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.execute(() -> {
                if (ok) {
                    ScreenUtil.setScreen(new MessageScreen(this.returnScreen, "Кастомная публикация отправлена",
                        finalSuccess, "Назад"));
                } else {
                    ScreenUtil.setScreen(new PublishSubmitScreen(this.formParent, this.returnScreen,
                        this.state, this.form, this.update, this.token, finalErrors));
                }
            });
        }
    }

    private String pullRequestBody(PublishService.Publication publication) {
        StringBuilder body = new StringBuilder();
        body.append("## ").append(this.update ? "Обновление" : "Первая публикация").append("\n\n");
        body.append("- Сборка: `").append(this.form.id).append("`\n");
        body.append("- Название: ").append(this.form.name).append("\n");
        body.append("- Версия: `").append(this.form.version).append("`\n");
        body.append("- Автор: ").append(this.form.author).append("\n");
        body.append("- Контакт: ").append(this.form.contact).append("\n");
        body.append("- Файлов в пакете: ").append(publication.files.size()).append("\n");
        body.append("\nПроверка: `key.json` + `proof.json` (SHA-256 with RSA по SHA-512 файлов).\n");
        body.append("После проверки перенесите `escrow.bin` в `PackKeys/escrow/")
            .append(this.form.id).append(".bin` и удалите его из CommunityPacks.\n");
        return body.toString();
    }

    private void setMessage(String text) {
        this.message = text;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 24);
        graphics.centeredText(this.font, UiText.fit(this.font, "КАСТОМНАЯ ПУБЛИКАЦИЯ", maxWidth),
            this.width / 2, 18, 0xFFFFFF);
        String subtitle = safe(this.form.name) + " • " + safe(this.form.version);
        graphics.centeredText(this.font, UiText.fit(this.font, subtitle, maxWidth),
            this.width / 2, 32, 0xFFE0E0E0);

        int y = 54;
        for (String line : UiText.wrap(this.font, this.message, maxWidth)) {
            if (y > 110) {
                break;
            }
            graphics.centeredText(this.font, line, this.width / 2, y, 0xFFDDDDDD);
            y += 10;
        }

        int barWidth = Math.min(260, Math.max(80, this.width - 40));
        int x = this.width / 2 - barWidth / 2;
        int barY = 96;
        graphics.fill(x - 1, barY - 1, x + barWidth + 1, barY + 11, 0xFF000000);
        graphics.fill(x, barY, x + barWidth, barY + 10, 0xFF444444);
        if (this.total > 0) {
            int filled = (int) Math.min(barWidth, this.done * barWidth / this.total);
            graphics.fill(x, barY, x + filled, barY + 10, 0xFF55FF55);
        } else {
            graphics.fill(x, barY, x + barWidth / 3, barY + 10, 0xFF55FF55);
        }
        String progress = this.total > 0
            ? Math.min(100, this.done * 100 / this.total) + "%"
            : formatBytes(this.done);
        graphics.centeredText(this.font, progress, this.width / 2, barY + 18, 0xFFAAAAAA);

        int hintBottom = this.height - 30;
        y = barY + 40;
        String hint = "Не закрывайте игру до появления результата. Проверка токена и отправка PR могут "
            + "занимать до 60 секунд из-за ожидания ответа GitHub.";
        for (String line : UiText.wrap(this.font, hint, maxWidth)) {
            if (y + 10 > hintBottom) {
                break;
            }
            graphics.centeredText(this.font, line, this.width / 2, y, 0xFFFF55);
            y += 10;
        }
        graphics.centeredText(this.font,
            UiText.fit(this.font, "PR: " + PublishService.COMMUNITY_REPO, maxWidth),
            this.width / 2, this.height - 18, 0xFF888888);
    }

    @Override
    public void onClose() {
        if (this.finished) {
            ScreenUtil.setScreen(this.returnScreen);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0";
        }
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(java.util.Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
    }
}
