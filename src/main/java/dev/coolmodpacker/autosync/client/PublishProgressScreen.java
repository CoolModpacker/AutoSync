package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.GitHubPublishService;
import dev.coolmodpacker.autosync.core.publish.PublishExporter;
import dev.coolmodpacker.autosync.core.publish.PublishForm;
import dev.coolmodpacker.autosync.core.publish.PublishService;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Runs the publication in the background and shows the PR progress. The game
 * keeps rendering; the task only reads local files and talks to GitHub.
 */
public class PublishProgressScreen extends BaseScreen {

    private final Screen returnScreen;
    private final Path gameDir;
    private final State state;
    private final PublishForm form;
    private final boolean update;
    private final char[] password;
    private final String token;
    private final boolean exportOnly;

    private volatile String message = "Подготовка...";
    private volatile long done;
    private volatile long total = -1;
    private volatile boolean started;
    private volatile boolean finished;

    public PublishProgressScreen(Screen returnScreen, Path gameDir, State state, PublishForm form,
                                 boolean update, char[] password, String token) {
        this(returnScreen, gameDir, state, form, update, password, token, false);
    }

    public PublishProgressScreen(Screen returnScreen, Path gameDir, State state, PublishForm form,
                                 boolean update, char[] password, String token, boolean exportOnly) {
        super(UiText.literal(exportOnly ? "Экспорт модпака" : "Публикация"));
        this.returnScreen = returnScreen;
        this.gameDir = gameDir;
        this.state = state;
        this.form = form;
        this.update = update;
        this.password = password;
        this.token = token;
        this.exportOnly = exportOnly;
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
        List<String> lines = new ArrayList<>();
        boolean success = false;
        try {
            setMessage("Сборка пакета...");
            PublishService.Publication publication = this.update
                ? PublishService.updatePublication(this.gameDir, this.form, this.state,
                    PlatformHelper.getInstance(), this.password)
                : PublishService.firstPublication(this.gameDir, this.form, this.state,
                    PlatformHelper.getInstance(), this.password);
            if (this.exportOnly) {
                setMessage("Экспорт модпака...");
                PublishExporter.Result export = PublishExporter.export(this.gameDir, publication,
                    (text, current, maximum) -> {
                        setMessage(text);
                        done = current;
                        total = maximum;
                    });
                success = true;
                finished = true;
                lines.add("Модпак экспортирован: " + export.fileCount() + " файлов.");
                lines.add("Папка: " + export.folder());
                lines.add("Архив: " + export.zip());
                lines.add("Загрузите папку packs/" + this.form.id
                    + " в форк CommunityPacks и откройте PR.");
                lines.add("Токен GitHub для экспорта не использовался.");
            } else {
                setMessage("Отправка файлов в GitHub...");
                String title = (this.update ? "Обновление " : "Новая сборка ") + this.form.name
                    + " " + this.form.version;
                String body = pullRequestBody(publication);
                GitHubPublishService.Result result = GitHubPublishService.publish(this.token, publication,
                    title, body, new GitHubPublishService.Progress() {
                        @Override
                        public void update(String text, int current) {
                            setMessage(text);
                            done = current;
                        }

                        @Override
                        public void total(int maximum) {
                            total = maximum;
                        }
                    });
                PublicationStore.Record record = new PublicationStore.Record();
                record.packId = this.form.id;
                record.name = this.form.name;
                record.version = this.form.version;
                record.prUrl = result.url;
                record.prNumber = result.number;
                record.branch = result.branch;
                record.status = "PR открыт";
                PublicationStore.add(this.gameDir, record);
                success = true;
                finished = true;
                lines.add("PR #" + result.number + " открыт.");
                lines.add(result.url);
                lines.add("Проверка и модерация выполняются вручную.");
                lines.add("Escrow-файл будет перенесён модератором в PackKeys.");
                if (result.login != null) {
                    lines.add("Отправлено от GitHub-аккаунта: " + result.login);
                }
            }
        } catch (Exception exception) {
            lines.add(message(exception));
        } finally {
            java.util.Arrays.fill(this.password, '\0');
        }
        String heading = success
            ? (this.exportOnly ? "Модпак экспортирован" : "Публикация отправлена")
            : (this.exportOnly ? "Экспорт не выполнен" : "Публикация не отправлена");
        List<String> finalLines = lines;
        finished = true;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.execute(() -> ScreenUtil.setScreen(new MessageScreen(this.returnScreen, heading,
                finalLines, "Назад")));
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
        graphics.centeredText(this.font, this.exportOnly ? "ЭКСПОРТ МОДПАКА" : "ПУБЛИКАЦИЯ",
            this.width / 2, 24, 0xFFFFFF);
        graphics.centeredText(this.font, this.form.name + " • " + this.form.version,
            this.width / 2, 38, 0xFFE0E0E0);
        graphics.centeredText(this.font, UiText.shortText(this.message, 70),
            this.width / 2, 70, 0xFFDDDDDD);

        int barWidth = Math.min(260, this.width - 50);
        int x = this.width / 2 - barWidth / 2;
        int y = 96;
        graphics.fill(x - 1, y - 1, x + barWidth + 1, y + 11, 0xFF000000);
        graphics.fill(x, y, x + barWidth, y + 10, 0xFF444444);
        if (this.total > 0) {
            int filled = (int) Math.min(barWidth, this.done * barWidth / this.total);
            graphics.fill(x, y, x + filled, y + 10, 0xFF55FF55);
        } else {
            graphics.fill(x, y, x + barWidth / 3, y + 10, 0xFF55FF55);
        }
        String progress = this.total > 0
            ? Math.min(100, this.done * 100 / this.total) + "%"
            : formatBytes(this.done);
        graphics.centeredText(this.font, progress, this.width / 2, y + 18, 0xFFAAAAAA);
        graphics.centeredText(this.font, "Не закрывайте игру до появления результата",
            this.width / 2, y + 42, 0xFFFF55);
        graphics.centeredText(this.font, this.exportOnly
                ? "Файлы: autosync/exports"
                : "PR: " + PublishService.COMMUNITY_REPO,
            this.width / 2, this.height - 32, 0xFF888888);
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
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
