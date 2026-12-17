package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.SafeModService;
import dev.coolmodpacker.autosync.core.publish.SafePublication;
import dev.coolmodpacker.autosync.core.publish.SafePublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search for mods that can be added to a safe publication. Results below
 * 5000 downloads are shown with the exact refusal reason, and the service
 * checks the download count again when the player presses Add.
 */
public class SafeModSearchScreen extends BaseScreen {

    private static final int ROW_HEIGHT = 24;
    private static final int PAGE_LIMIT = 30;

    private final Screen parent;
    private final State state;
    private final SafePublication publication;
    private final List<SafeModService.Hit> hits = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private EditBox queryBox;
    private String query = "";
    private int sourceIndex;
    private boolean busy;
    private boolean searched;
    private int generation;
    private int page;
    private int pageSize = 1;
    private int pageCount = 1;
    private int listTop;
    private int listBottom;
    private int rowX;
    private int rowWidth;
    private String status = "Введите название мода и нажмите «Найти».";
    private int statusColor = 0xFFAAAAAA;

    public SafeModSearchScreen(Screen parent, State state, SafePublication publication) {
        super(UiText.literal("Добавить мод"));
        this.parent = parent;
        this.state = state;
        this.publication = publication;
    }

    @Override
    protected void init() {
        this.publication.normalize();
        int margin = 10;
        int width = Math.max(160, this.width - margin * 2);
        int x = this.width / 2 - width / 2;

        this.queryBox = new EditBox(this.font, x, 36, width, 18, UiText.literal("Название мода"));
        this.queryBox.setMaxLength(120);
        this.queryBox.setValue(this.query);
        EditBoxes.hint(this.queryBox, UiText.literal("Например, JEI или Sodium"));
        this.addRenderableWidget(this.queryBox);

        int gap = 4;
        int searchWidth = Math.min(120, Math.max(56, this.font.width("Найти") + 16));
        int sourceWidth = Math.min(190, Math.max(90, this.font.width("Источник: CurseForge") + 16));
        if (sourceWidth + gap + searchWidth > width) {
            searchWidth = Math.max(48, Math.min(searchWidth, width / 3));
            sourceWidth = Math.max(60, width - gap - searchWidth);
        }
        addRenderableWidget(Buttons.builder(UiText.literal(fit(sourceLabel(), sourceWidth - 8)),
                button -> {
                    captureQuery();
                    this.sourceIndex = (this.sourceIndex + 1) % 3;
                    startSearch();
                })
            .tooltip(UiText.literal("Переключить источник: все, Modrinth или CurseForge"))
            .bounds(x, 58, sourceWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Найти", searchWidth - 8)),
                button -> startSearch())
            .tooltip(UiText.literal("Искать моды с учётом загрузчика и версии Minecraft"))
            .bounds(x + width - searchWidth, 58, searchWidth, 20).build());

        this.listTop = 104;
        this.listBottom = this.height - 56;
        if (this.listBottom < this.listTop + ROW_HEIGHT) {
            this.listBottom = this.listTop + ROW_HEIGHT;
        }
        this.pageSize = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        this.pageCount = Math.max(1, (this.hits.size() + this.pageSize - 1) / this.pageSize);
        if (this.page >= this.pageCount) {
            this.page = this.pageCount - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        this.rowWidth = Math.max(120, Math.min(430, this.width - 20));
        this.rowX = this.width / 2 - this.rowWidth / 2;

        int from = this.page * this.pageSize;
        int to = Math.min(this.hits.size(), from + this.pageSize);
        for (int i = from; i < to; i++) {
            final SafeModService.Hit hit = this.hits.get(i);
            if (hit == null) {
                continue;
            }
            int y = this.listTop + (i - from) * ROW_HEIGHT;
            addRenderableWidget(Buttons.builder(UiText.literal(fit(rowLabel(hit), this.rowWidth - 8)),
                    button -> add(hit))
                .tooltip(UiText.literal(hit.canAdd()
                    ? "Добавить мод в публикацию"
                    : hit.blockedReason()))
                .bounds(this.rowX, y, this.rowWidth, ROW_HEIGHT - 2).build());
        }

        int bottom = this.height - 26;
        int backWidth = Math.min(110, Math.max(56, this.font.width("Назад") + 16));
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, backWidth, 20).build());

        int navWidth = 28;
        int right = this.width - 8;
        Button next = Buttons.builder(UiText.literal("▶"), button -> {
            if (this.page + 1 < this.pageCount) {
                this.page++;
                this.rebuild();
            }
        }).bounds(right - navWidth, bottom, navWidth, 20).build();
        next.active = this.page + 1 < this.pageCount;
        addRenderableWidget(next);
        Button prev = Buttons.builder(UiText.literal("◀"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(right - navWidth * 2 - 44, bottom, navWidth, 20).build();
        prev.active = this.page > 0;
        addRenderableWidget(prev);

        if (!this.searched && !this.busy) {
            startSearch();
        }
    }

    private String sourceKey() {
        return this.sourceIndex == 1 ? SafeModService.SOURCE_MODRINTH
            : this.sourceIndex == 2 ? SafeModService.SOURCE_CURSEFORGE : "all";
    }

    private String sourceLabel() {
        return this.sourceIndex == 1 ? "Источник: Modrinth"
            : this.sourceIndex == 2 ? "Источник: CurseForge" : "Источник: все";
    }

    private void captureQuery() {
        if (this.queryBox != null) {
            this.query = this.queryBox.getValue().trim();
        }
    }

    private void startSearch() {
        captureQuery();
        this.busy = true;
        this.searched = true;
        this.status = "Поиск в Modrinth и CurseForge...";
        this.statusColor = 0xFFFF55;
        int myGeneration = ++this.generation;
        final String text = this.query;
        final String source = sourceKey();
        Thread thread = new Thread(() -> {
            SafeModService.SearchResult found = null;
            String error = null;
            try {
                found = SafeModService.search(text, this.publication.loader,
                    this.publication.minecraftVersion, source, PAGE_LIMIT);
            } catch (Exception exception) {
                error = message(exception);
            }
            final SafeModService.SearchResult finalFound = found;
            final String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.busy = false;
                    if (finalFound != null) {
                        this.hits.clear();
                        this.hits.addAll(finalFound.hits);
                        this.warnings.clear();
                        this.warnings.addAll(finalFound.warnings);
                        this.page = 0;
                        if (this.hits.isEmpty()) {
                            this.status = this.warnings.isEmpty()
                                ? "Ничего не найдено. Измените запрос или источник."
                                : "Не удалось получить результаты: " + this.warnings.get(0);
                            this.statusColor = this.warnings.isEmpty() ? 0xFFFF55 : 0xFF7777;
                        } else {
                            this.status = "Найдено: " + this.hits.size()
                                + " • показаны первые " + PAGE_LIMIT;
                            this.statusColor = 0xFFAAAAAA;
                        }
                    } else {
                        this.status = "Ошибка поиска: " + finalError;
                        this.statusColor = 0xFF7777;
                    }
                    this.rebuild();
                });
            }
        }, "AutoSync-safe-search");
        thread.setDaemon(true);
        thread.start();
        this.rebuild();
    }

    private void add(SafeModService.Hit hit) {
        if (this.busy || hit == null) {
            return;
        }
        String blocked = hit.blockedReason();
        if (blocked != null) {
            this.status = blocked;
            this.statusColor = 0xFF7777;
            this.rebuild();
            return;
        }
        this.busy = true;
        this.status = "Добавление: " + hit.displayName() + "...";
        this.statusColor = 0xFFFF55;
        int myGeneration = ++this.generation;
        Thread thread = new Thread(() -> {
            SafeModService.AddResult result = SafeModService.add(this.publication, hit);
            String saveWarning = result != null && result.ok ? persist() : null;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.busy = false;
                    if (result != null && result.ok) {
                        this.status = "Добавлен: " + result.mod.displayName()
                            + (saveWarning == null ? "" : " • " + saveWarning);
                        this.statusColor = saveWarning == null ? 0x55FF55 : 0xFFFF55;
                    } else {
                        this.status = result == null ? "Не удалось добавить мод"
                            : result.error;
                        this.statusColor = 0xFF7777;
                    }
                    this.rebuild();
                });
            }
        }, "AutoSync-safe-add");
        thread.setDaemon(true);
        thread.start();
        this.rebuild();
    }

    private String persist() {
        if (this.publication.id == null
            || !this.publication.id.matches("[a-z0-9][a-z0-9-]{1,63}")) {
            return "нажмите «Сохранить» в редакторе";
        }
        try {
            SafePublicationStore.save(PlatformHelper.getInstance().getGameDir(), this.publication);
            return null;
        } catch (Exception exception) {
            return "не сохранено: " + message(exception);
        }
    }

    private String rowLabel(SafeModService.Hit hit) {
        String downloads = hit.downloads > 0
            ? String.format(Locale.ROOT, "%,d", hit.downloads).replace(',', ' ') + " загрузок"
            : "загрузки неизвестны";
        String blocked = hit.blockedReason();
        if (blocked != null) {
            return blocked + " • " + hit.displayName() + " • " + downloads
                + " • " + hit.sourceLabel();
        }
        return hit.displayName() + " • " + downloads + " • " + hit.sourceLabel();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, fit("ДОБАВИТЬ МОД", maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        String subtitle = this.publication.loader + " " + this.publication.minecraftVersion
            + " • минимум 5000 загрузок";
        graphics.centeredText(this.font, fit(subtitle, maxWidth),
            this.width / 2, 22, 0xFFAAAAAA);

        int y = 82;
        for (String line : UiText.wrap(this.font, this.status, maxWidth)) {
            if (y + 10 > this.listTop) {
                return;
            }
            graphics.centeredText(this.font, line, this.width / 2, y, this.statusColor);
            y += 10;
        }
        if (!this.warnings.isEmpty() && this.listTop - y >= 10) {
            String warning = "Предупреждение: " + this.warnings.get(0);
            graphics.centeredText(this.font, fit(warning, maxWidth),
                this.width / 2, y, 0xFFFF55);
        }
        if (!this.busy && this.searched && this.hits.isEmpty()) {
            graphics.centeredText(this.font,
                fit("Измените запрос или источник и нажмите «Найти».", maxWidth),
                this.width / 2, this.listTop + 8, 0xFFAAAAAA);
        }
        if (this.pageCount > 1) {
            String info = "Страница " + (this.page + 1) + " из " + this.pageCount;
            graphics.centeredText(this.font, fit(info, maxWidth),
                this.width / 2, this.height - 40, 0xFFAAAAAA);
        }
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    @Override
    public void onClose() {
        this.generation++;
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
