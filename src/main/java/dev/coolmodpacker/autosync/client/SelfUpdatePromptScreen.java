package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ReleaseNotes;
import dev.coolmodpacker.autosync.core.SelfUpdate;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.StateStore;
import dev.coolmodpacker.autosync.core.UpdateEngine;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Self-update offer with release notes loaded from GitHub. «Позже» closes
 * the prompt for now (it will be offered again on the title screen),
 * «Не предлагать версию» stores state.ignore("mod", version), and
 * «Обновить» starts the verified jar download.
 */
public class SelfUpdatePromptScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final String currentVersion;
    private final SelfUpdate update;
    private ReleaseNotes.Info info;
    private boolean started;
    private volatile String status;
    private volatile int statusColor = 0xFFAAAAAA;

    public SelfUpdatePromptScreen(Screen parent, State state, String currentVersion,
                                  SelfUpdate update) {
        super(UiText.literal("Обновление AutoSync"));
        this.parent = parent;
        this.state = state;
        this.currentVersion = currentVersion;
        this.update = update;
    }

    @Override
    protected void init() {
        if (!this.started) {
            this.started = true;
            Thread thread = new Thread(() -> {
                ReleaseNotes.Info loaded = ReleaseNotes.fetch(this.update.version);
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.info = loaded;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            }, "AutoSync-release-notes");
            thread.setDaemon(true);
            thread.start();
        }

        int gap = 4;
        int left = 8;
        int right = this.width - 8;
        int available = Math.max(120, right - left);
        int width2 = Math.max(56, (available - gap) / 2);
        int left2 = this.width / 2 - (width2 * 2 + gap) / 2;

        int bottom = this.height - 26;
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Позже", width2 - 8)),
                button -> postpone())
            .tooltip(UiText.literal("Скрыть предложение; при возврате на титульный экран оно появится снова"))
            .bounds(left2, bottom, width2, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Обновить", width2 - 8)),
                button -> startUpdate())
            .tooltip(UiText.literal("Скачать jar, проверить SHA-512 и заменить текущий файл"))
            .bounds(left2 + width2 + gap, bottom, width2, 20).build());

        int row = bottom - 24;
        int width3 = Math.max(72, (available - gap) / 2);
        int left3 = this.width / 2 - (width3 * 2 + gap) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Не предлагать версию", width3 - 8)),
                button -> ignoreVersion())
            .tooltip(UiText.literal("Больше не предлагать AutoSync версии " + text(this.update.version)))
            .bounds(left3, row, width3, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Страница релиза", width3 - 8)),
                button -> openReleasePage())
            .tooltip(UiText.literal("Открыть страницу релиза в браузере"))
            .bounds(left3 + width3 + gap, row, width3, 20).build());

        int headerY = notesHeaderY();
        boolean hasNotes = this.info != null && !blank(this.info.notes);
        if (hasNotes && headerY + 12 <= this.height - 60) {
            int btnWidth = Math.min(150, Math.max(90, this.font.width("Все изменения") + 16));
            int btnX = this.width - 8 - btnWidth;
            addRenderableWidget(Buttons.builder(UiText.literal(fit("Все изменения", btnWidth - 8)),
                    button -> openAllNotes())
                .tooltip(UiText.literal("Открыть полный текст описания релиза"))
                .bounds(btnX, headerY - 4, btnWidth, 18).build());
        }
    }

    private List<String> urlLines(int maxWidth) {
        String url = this.info != null && !blank(this.info.url)
            ? this.info.url : ReleaseNotes.url(this.update.version);
        return UiText.wrap(this.font, "Релиз: " + url, maxWidth);
    }

    private List<String> noteLines(int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (this.info == null) {
            lines.add("Загрузка описания релиза...");
            return lines;
        }
        if (blank(this.info.notes)) {
            if (!blank(this.info.error)) {
                lines.add("Описание не загрузилось: " + this.info.error
                    + ". Откройте страницу релиза.");
            } else {
                lines.add("Описание релиза не опубликовано. Откройте страницу релиза.");
            }
            return lines;
        }
        for (String raw : this.info.notes.split("\\r?\\n")) {
            String line = plain(raw);
            if (line.trim().isEmpty()) {
                if (!lines.isEmpty() && !lines.get(lines.size() - 1).isEmpty()) {
                    lines.add("");
                }
                continue;
            }
            for (String wrapped : UiText.wrap(this.font, line, maxWidth)) {
                lines.add(wrapped);
            }
        }
        if (lines.isEmpty()) {
            lines.add("Описание релиза пустое. Откройте страницу релиза.");
        }
        return lines;
    }

    private int notesHeaderY() {
        int maxWidth = Math.max(80, this.width - 20);
        int urlCount = Math.min(2, urlLines(maxWidth).size());
        return 36 + Math.max(1, urlCount) * 10 + 4;
    }

    private int notesTop() {
        return notesHeaderY() + 14;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, fit("ДОСТУПНО ОБНОВЛЕНИЕ AUTOSYNC", maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        String versions = "Сейчас: " + text(this.currentVersion)
            + " • новая: " + text(this.update.version);
        if (this.update.size != null && this.update.size > 0) {
            versions += " • " + formatBytes(this.update.size);
        }
        graphics.centeredText(this.font, fit(versions, maxWidth),
            this.width / 2, 24, 0xFFFF55);

        int y = 36;
        List<String> urls = urlLines(maxWidth);
        int shownUrls = 0;
        for (String line : urls) {
            if (shownUrls >= 2) {
                break;
            }
            graphics.centeredText(this.font, line, this.width / 2, y, 0xFFAAAAAA);
            y += 10;
            shownUrls++;
        }

        int headerY = notesHeaderY();
        graphics.text(this.font, "Что нового:", 12, headerY, 0xFFCCCCCC, false);
        List<String> notes = noteLines(maxWidth);

        int notesBottom = this.height - 66;
        int ny = notesTop();
        int maxLines = Math.max(1, (notesBottom - ny) / 10);
        int shown = 0;
        for (String line : notes) {
            if (shown >= maxLines || ny + 10 > notesBottom) {
                break;
            }
            graphics.text(this.font, fit(line, maxWidth), 12, ny, 0xFFDDDDDD, false);
            ny += 10;
            shown++;
        }
        if (notes.size() > shown && ny + 10 <= notesBottom) {
            graphics.text(this.font, fit("… ещё " + (notes.size() - shown)
                + " строк — нажмите «Все изменения»", maxWidth),
                12, ny, 0xFF888888, false);
        }
        if (!blank(this.status)) {
            int statusY = this.height - 64;
            for (String line : UiText.wrap(this.font, this.status, maxWidth)) {
                if (statusY + 10 > this.height - 52) {
                    return;
                }
                graphics.centeredText(this.font, line, this.width / 2, statusY, this.statusColor);
                statusY += 10;
            }
        }
    }

    private void openAllNotes() {
        List<String> lines = new ArrayList<>();
        if (this.info != null && !blank(this.info.title)) {
            lines.add(this.info.title);
        }
        lines.add("Релиз: " + (this.info != null && !blank(this.info.url)
            ? this.info.url : ReleaseNotes.url(this.update.version)));
        if (this.info != null && !blank(this.info.notes)) {
            for (String raw : this.info.notes.split("\\r?\\n")) {
                lines.add(plain(raw));
            }
        }
        ScreenUtil.setScreen(new PagedTextScreen(this, "Что нового в AutoSync "
            + text(this.update.version), lines));
    }

    private void postpone() {
        AutoSyncClient.selfUpdatePromptPostponed(this.parent);
        ScreenUtil.setScreen(this.parent);
    }

    private void ignoreVersion() {
        this.state.ignore("mod", this.update.version);
        try {
            StateStore.save(PlatformHelper.getInstance().getGameDir(), this.state);
        } catch (Exception exception) {
            this.status = "Не удалось сохранить отказ от версии: " + message(exception);
            this.statusColor = 0xFF7777;
            this.rebuild();
            return;
        }
        AutoSyncClient.clearPendingSelfUpdate();
        AutoSyncClient.selfUpdatePromptClosed();
        ScreenUtil.setScreen(this.parent);
    }

    private void openReleasePage() {
        String url = this.info != null && !blank(this.info.url)
            ? this.info.url : ReleaseNotes.url(this.update.version);
        try {
            net.minecraft.Util.getPlatform().openUri(url);
            this.status = "Открыта страница релиза: " + url;
            this.statusColor = 0x55FF55;
        } catch (Exception exception) {
            this.status = "Не удалось открыть браузер: " + message(exception) + " • " + url;
            this.statusColor = 0xFF7777;
        }
        this.rebuild();
    }

    private void startUpdate() {
        AutoSyncClient.clearPendingSelfUpdate();
        AutoSyncClient.selfUpdatePromptClosed();
        PlatformHelper platform = PlatformHelper.getInstance();
        ScreenUtil.setScreen(new ProgressScreen(this.parent, this.state, "Обновление AutoSync",
            listener -> UpdateEngine.applySelf(platform, this.update, listener)));
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    private static String plain(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("^\\s*#{1,6}\\s*", "")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .replaceAll("\\s+$", "");
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String text(String value) {
        return blank(value) ? "нет" : value;
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    @Override
    public void onClose() {
        postpone();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
