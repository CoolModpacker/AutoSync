package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.GitHubStatusService;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.core.publish.SafePublication;
import dev.coolmodpacker.autosync.core.publish.SafePublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Details of a custom (GitHub pull request) or safe publication. Shows every
 * stored status, rejection reason and, for safe publications, the selected
 * mods with pagination and a detail page per mod.
 */
public class PublicationDetailsScreen extends BaseScreen {

    private static final int ROW_HEIGHT = 20;

    private final Screen parent;
    private final State state;
    private PublicationStore.Record record;
    private SafePublication safe;
    private final List<String> headerLines = new ArrayList<>();
    private final List<Integer> headerColors = new ArrayList<>();
    private final List<SafePublication.Mod> mods = new ArrayList<>();
    private int displayedHeaders;
    private int page;
    private int pageSize = 1;
    private int pageCount = 1;
    private int listTop;
    private int listBottom;
    private int rowX;
    private int rowWidth;
    private int pageInfoCenterX;
    private String statusMessage;
    private int statusColor = 0xFFAAAAAA;
    private boolean busy;

    public PublicationDetailsScreen(Screen parent, State state, PublicationStore.Record record,
                                    SafePublication safe) {
        super(UiText.literal("Детали публикации"));
        this.parent = parent;
        this.state = state;
        this.record = record;
        this.safe = safe;
    }

    @Override
    protected void init() {
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        if (this.record == null && this.safe != null) {
            this.record = findRecord(gameDir, this.safe.id, true);
        }
        if (this.safe == null && this.record != null) {
            String safeId = this.record.safePublicationId == null || this.record.safePublicationId.trim().isEmpty()
                ? this.record.packId : this.record.safePublicationId;
            this.safe = SafePublicationStore.load(gameDir, safeId);
        }
        if (this.record == null && this.safe != null) {
            this.record = findRecord(gameDir, this.safe.id, true);
        }
        if (this.record != null) {
            PublicationStore.normalize(this.record);
        }
        if (this.safe != null) {
            this.safe.normalize();
        }
        buildHeader();
        this.mods.clear();
        if (this.safe != null && this.safe.mods != null) {
            this.mods.addAll(this.safe.mods);
        }

        int headerSpace = Math.max(20, this.height - 92 - 20);
        int maxHeaderLines = Math.max(1, Math.min(this.headerLines.size(),
            Math.max(1, headerSpace / 10)));
        this.displayedHeaders = Math.min(this.headerLines.size(), maxHeaderLines);
        this.listTop = 24 + this.displayedHeaders * 10 + 4;
        this.listBottom = Math.max(this.listTop + ROW_HEIGHT, this.height - 68);
        this.pageSize = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        this.pageCount = Math.max(1, (this.mods.size() + this.pageSize - 1) / this.pageSize);
        if (this.page >= this.pageCount) {
            this.page = this.pageCount - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        this.rowWidth = Math.max(100, Math.min(430, this.width - 24));
        this.rowX = this.width / 2 - this.rowWidth / 2;

        buildButtons();
        buildModRows();
    }

    private PublicationStore.Record findRecord(Path gameDir, String id, boolean safeType) {
        if (id == null || id.trim().isEmpty()) {
            return null;
        }
        for (PublicationStore.Record item : PublicationStore.load(gameDir)) {
            if (item == null) {
                continue;
            }
            PublicationStore.normalize(item);
            boolean matches = id.equals(item.packId) || id.equals(item.safePublicationId);
            if (!matches) {
                continue;
            }
            if (!safeType || PublicationStore.TYPE_PUBLICATION.equals(item.type)) {
                return item;
            }
        }
        return null;
    }

    private void buildHeader() {
        this.headerLines.clear();
        this.headerColors.clear();
        if (this.safe != null) {
            addHeader("Публикация без ключа и PR", 0xFFFFFFFF);
            addHeader("ID: " + text(this.safe.id) + " • версия: " + text(this.safe.version), 0xDDDDDD);
            addHeader("Название: " + text(this.safe.name), 0xDDDDDD);
            addHeader("Автор: " + text(this.safe.author) + " • " + text(this.safe.loader)
                + (blank(this.safe.loaderVersion) ? "" : " " + this.safe.loaderVersion)
                + " • Minecraft " + text(this.safe.minecraftVersion), 0xAAAAAA);
            addHeader("Модов: " + this.safe.modCount(), 0xAAAAAA);
            if (this.record != null && !blank(this.record.exportedAt)) {
                addHeader("Экспортировано: " + this.record.exportedAt
                    + (blank(this.record.exportFormat) ? "" : " • формат: " + this.record.exportFormat),
                    0x55FF55);
            } else {
                addHeader("Экспорт ещё не выполнялся.", 0xFFAAAAAA);
            }
            if (!blank(this.safe.description)) {
                addHeader("Описание: " + this.safe.description, 0xCCCCCC);
            }
            return;
        }
        if (this.record == null) {
            addHeader("Запись публикации не найдена.", 0xFF5555);
            return;
        }
        addHeader("Кастомная публикация (GitHub PR)", 0xFFFFFFFF);
        addHeader("ID: " + text(this.record.packId) + " • версия: " + text(this.record.version), 0xDDDDDD);
        addHeader("Название: " + text(this.record.name), 0xDDDDDD);
        addHeader("PR #" + this.record.prNumber
            + (blank(this.record.prUrl) ? "" : " • " + this.record.prUrl), 0xAAAAAA);
        String status = statusLabel(this.record.status);
        int statusColor = "закрыт".equals(status) ? 0xFF5555
            : "принят".equals(status) ? 0x55FF55 : 0xFFFF55;
        addHeader("Статус: " + status, statusColor);
        if (!blank(this.record.statusReason)) {
            addHeader("Причина: " + this.record.statusReason, 0xFF7777);
        }
        if (!blank(this.record.statusCheckedAt)) {
            addHeader("Статус проверен: " + this.record.statusCheckedAt, 0xAAAAAA);
        }
        if (!blank(this.record.branch)) {
            addHeader("Ветка: " + this.record.branch, 0xAAAAAA);
        }
        if (!blank(this.record.createdAt)) {
            addHeader("Создано: " + this.record.createdAt, 0xAAAAAA);
        }
    }

    private void addHeader(String text, int color) {
        this.headerLines.add(text == null ? "" : text);
        this.headerColors.add(color);
    }

    private void buildButtons() {
        int gap = 4;
        int bottom = this.height - 26;
        int backWidth = buttonWidth("Назад", 110);
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", backWidth - 8)),
            button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, backWidth, 20).build());

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (this.safe != null) {
            labels.add("Редактировать");
            actions.add(() -> ScreenUtil.setScreen(new SafePublicationEditorScreen(this, this.state, this.safe)));
            labels.add("Экспортировать");
            actions.add(() -> ScreenUtil.setScreen(new ModpackExportScreen(this, this.state, this.safe)));
        } else if (this.record != null) {
            labels.add("Проверить статус");
            actions.add(this::refreshStatus);
            labels.add("Обновить публикацию");
            actions.add(() -> ScreenUtil.setScreen(new PublishFormScreen(this, this.state, true)));
            if (!blank(this.record.prUrl)) {
                labels.add("Открыть PR");
                actions.add(this::openPr);
            }
        }

        int actionY = this.height - 50;
        int available = Math.max(120, this.width - 16);
        int count = labels.size();
        if (count > 0) {
            int buttonWidth = Math.max(40, (available - gap * (count - 1)) / count);
            int x = 8;
            for (int i = 0; i < count; i++) {
                final int index = i;
                Button button = Buttons.builder(
                        UiText.literal(fit(labels.get(i), buttonWidth - 8)),
                        b -> actions.get(index).run())
                    .bounds(x, actionY, buttonWidth, 20).build();
                button.active = !(i == 0 && this.safe == null && this.busy);
                addRenderableWidget(button);
                x += buttonWidth + gap;
            }
        }

        this.pageInfoCenterX = this.width / 2;
        if (this.pageCount > 1) {
            int navWidth = 26;
            int right = this.width - 8;
            int nextX = right - navWidth;
            int prevX = nextX - 4 - navWidth;
            Button next = Buttons.builder(UiText.literal("▶"), b -> {
                if (this.page + 1 < this.pageCount) {
                    this.page++;
                    this.rebuild();
                }
            }).bounds(nextX, bottom, navWidth, 20).build();
            next.active = this.page + 1 < this.pageCount;
            addRenderableWidget(next);
            Button prev = Buttons.builder(UiText.literal("◀"), b -> {
                if (this.page > 0) {
                    this.page--;
                    this.rebuild();
                }
            }).bounds(prevX, bottom, navWidth, 20).build();
            prev.active = this.page > 0;
            addRenderableWidget(prev);
            int leftLimit = 8 + backWidth + 4;
            int rightLimit = prevX - 4;
            if (rightLimit > leftLimit) {
                this.pageInfoCenterX = (leftLimit + rightLimit) / 2;
            }
        }
    }

    private void buildModRows() {
        if (this.safe == null) {
            return;
        }
        int from = this.page * this.pageSize;
        int to = Math.min(this.mods.size(), from + this.pageSize);
        for (int i = from; i < to; i++) {
            final SafePublication.Mod mod = this.mods.get(i);
            if (mod == null) {
                continue;
            }
            String line = mod.displayName()
                + (blank(mod.version) ? "" : " " + mod.version)
                + " [" + mod.sourceLabel() + "]"
                + (mod.downloads > 0 ? " • " + mod.downloads + " загрузок" : "");
            int width = this.rowWidth;
            int y = this.listTop + (i - from) * ROW_HEIGHT;
            Button row = Buttons.builder(UiText.literal(fit(line, width - 10)),
                button -> ScreenUtil.setScreen(new PagedTextScreen(this,
                    "Мод публикации", modDetails(mod))))
                .tooltip(UiText.literal("Открыть подробную карточку мода"))
                .bounds(this.rowX, y, width, ROW_HEIGHT - 2).build();
            addRenderableWidget(row);
        }
    }

    private List<String> modDetails(SafePublication.Mod mod) {
        List<String> lines = new ArrayList<>();
        lines.add("Название: " + mod.displayName());
        lines.add("Источник: " + mod.sourceLabel());
        lines.add("ID проекта: " + text(mod.projectId));
        lines.add("ID версии: " + text(mod.versionId));
        lines.add("ID файла: " + text(mod.fileId));
        lines.add("Версия: " + text(mod.version));
        lines.add("Автор: " + text(mod.author));
        lines.add("Файл: " + text(mod.fileName));
        lines.add("Загрузок: " + mod.downloads);
        lines.add("Размер: " + (mod.size == null ? "неизвестно" : mod.size + " байт"));
        lines.add("SHA-1: " + text(mod.sha1));
        lines.add("SHA-512: " + text(mod.sha512));
        lines.add("Ссылка: " + text(mod.downloadUrl));
        return lines;
    }

    private void refreshStatus() {
        if (this.busy || this.record == null) {
            return;
        }
        int pr = GitHubStatusService.prNumber(this.record);
        if (pr <= 0) {
            this.statusMessage = "У записи нет номера PR для проверки.";
            this.statusColor = 0xFFFF55;
            this.rebuild();
            return;
        }
        this.busy = true;
        this.statusMessage = "Проверка статуса PR #" + pr + "...";
        this.statusColor = 0xFFFF55;
        this.rebuild();
        final String packId = this.record.packId;
        final String version = this.record.version;
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            String error = null;
            GitHubStatusService.Status status = null;
            String token = null;
            try {
                token = PublicationStore.loadToken(gameDir);
            } catch (Exception exception) {
                error = "Не удалось прочитать github.token: " + message(exception);
            }
            if (error == null) {
                try {
                    status = GitHubStatusService.checkPull(pr, token);
                } catch (Exception exception) {
                    error = message(exception);
                }
            }
            final String finalError = error;
            final GitHubStatusService.Status finalStatus = status;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    if (finalStatus != null) {
                        this.record.status = PublicationStore.normalizeStatus(finalStatus.status);
                        this.record.statusReason = finalStatus.reason;
                        this.record.statusCheckedAt = finalStatus.checkedAt;
                        boolean updated = PublicationStore.updatePrStatus(PlatformHelper.getInstance().getGameDir(),
                            packId, version, finalStatus.status, finalStatus.reason, finalStatus.checkedAt);
                        if (!updated) {
                            try {
                                PublicationStore.add(PlatformHelper.getInstance().getGameDir(), this.record);
                            } catch (Exception exception) {
                                this.statusMessage = "Статус получен, но не сохранён: " + message(exception);
                                this.statusColor = 0xFFFF55;
                                this.rebuild();
                                return;
                            }
                        }
                        this.statusMessage = "Статус обновлён: " + statusLabel(finalStatus.status)
                            + (blank(finalStatus.reason) ? "" : " • " + finalStatus.reason);
                        this.statusColor = "closed".equals(finalStatus.status) ? 0xFF5555 : 0x55FF55;
                    } else {
                        this.statusMessage = "Не удалось проверить статус: " + finalError;
                        this.statusColor = 0xFF5555;
                    }
                    this.rebuild();
                });
            }
        }, "AutoSync-pr-details");
        thread.setDaemon(true);
        thread.start();
    }

    private void openPr() {
        if (this.record == null || blank(this.record.prUrl)) {
            return;
        }
        try {
            net.minecraft.Util.getPlatform().openUri(this.record.prUrl);
            this.statusMessage = "Открыта ссылка PR: " + this.record.prUrl;
            this.statusColor = 0xAAAAAA;
        } catch (Exception exception) {
            this.statusMessage = "Не удалось открыть ссылку: " + message(exception);
            this.statusColor = 0xFF5555;
        }
        this.rebuild();
    }

    private int buttonWidth(String label, int max) {
        return Math.min(max, Math.max(50, this.font.width(label) + 14));
    }

    private String fit(String label, int maxWidth) {
        return UiText.fit(this.font, label, Math.max(10, maxWidth));
    }

    private static String statusLabel(String status) {
        String value = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return "создана";
        }
        if (value.contains("merge") || value.contains("принят") || value.contains("слит")) {
            return "принят";
        }
        if (value.contains("closed") || value.contains("закрыт") || value.contains("отклон")) {
            return "закрыт";
        }
        if (value.contains("export") || value.contains("экспорт")) {
            return "экспортировано";
        }
        if (value.contains("saved") || value.contains("сохран")) {
            return "сохранено";
        }
        if (value.contains("open") || value.contains("открыт")) {
            return "открыт";
        }
        return status;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(60, this.width - 24);
        String title = this.safe != null ? "ПУБЛИКАЦИЯ" : "КАСТОМНАЯ ПУБЛИКАЦИЯ";
        graphics.centeredText(this.font, fit(title, maxWidth), this.width / 2, 10, 0xFFFFFF);
        int y = 24;
        for (int i = 0; i < this.displayedHeaders && i < this.headerLines.size(); i++) {
            String line = this.headerLines.get(i);
            if (i == this.displayedHeaders - 1 && this.displayedHeaders < this.headerLines.size()) {
                line = "… " + (this.headerLines.size() - this.displayedHeaders) + " строк скрыто";
            }
            int color = i < this.headerColors.size() ? this.headerColors.get(i) : 0xDDDDDD;
            graphics.text(this.font, fit(line, maxWidth), 12, y, color, false);
            y += 10;
        }
        if (this.safe != null) {
            if (this.mods.isEmpty()) {
                if (this.listTop + 10 < this.listBottom) {
                    graphics.centeredText(this.font,
                        fit("В публикации пока нет модов. Нажмите «Редактировать» и добавьте моды.", maxWidth),
                        this.width / 2, this.listTop + 6, 0xFFAAAAAA);
                }
            }
        }
        if (!blank(this.statusMessage)) {
            graphics.centeredText(this.font, fit(this.statusMessage, maxWidth),
                this.width / 2, this.height - 62, this.statusColor);
        }
        if (this.pageCount > 1) {
            String info = "Стр. " + (this.page + 1) + "/" + this.pageCount;
            graphics.centeredText(this.font, fit(info, Math.max(40, this.width / 2)),
                this.pageInfoCenterX, this.height - 21, 0xFFCCCCCC);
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

    private static String text(String value) {
        return blank(value) ? "нет" : value;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
            ? exception.getClass().getSimpleName() : text;
    }
}
