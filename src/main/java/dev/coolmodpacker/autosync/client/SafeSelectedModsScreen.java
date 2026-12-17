package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.SafePublication;
import dev.coolmodpacker.autosync.core.publish.SafePublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Selected mods of a safe publication with paging, removal and a shortcut
 * to the Modrinth/CurseForge search. Changes are written through
 * SafePublicationStore when the publication already has a valid ID.
 */
public class SafeSelectedModsScreen extends BaseScreen {

    private static final int ROW_HEIGHT = 22;

    private final Screen parent;
    private final State state;
    private final SafePublication publication;
    private final List<SafePublication.Mod> mods = new ArrayList<>();
    private int page;
    private int pageSize = 1;
    private int pageCount = 1;
    private int listTop;
    private int listBottom;
    private int rowX;
    private int rowWidth;
    private String status = "";
    private int statusColor = 0xFFAAAAAA;

    public SafeSelectedModsScreen(Screen parent, State state, SafePublication publication) {
        super(UiText.literal("Моды публикации"));
        this.parent = parent;
        this.state = state;
        this.publication = publication;
    }

    @Override
    protected void init() {
        this.publication.normalize();
        this.mods.clear();
        if (this.publication.mods != null) {
            this.mods.addAll(this.publication.mods);
        }
        this.listTop = 48;
        this.listBottom = this.height - 58;
        if (this.listBottom < this.listTop + ROW_HEIGHT) {
            this.listBottom = this.listTop + ROW_HEIGHT;
        }
        this.pageSize = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        this.pageCount = Math.max(1, (this.mods.size() + this.pageSize - 1) / this.pageSize);
        if (this.page >= this.pageCount) {
            this.page = this.pageCount - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        this.rowWidth = Math.max(120, Math.min(430, this.width - 24));
        this.rowX = this.width / 2 - this.rowWidth / 2;

        int from = this.page * this.pageSize;
        int to = Math.min(this.mods.size(), from + this.pageSize);
        for (int i = from; i < to; i++) {
            final SafePublication.Mod mod = this.mods.get(i);
            if (mod == null) {
                continue;
            }
            String line = mod.displayName()
                + (blank(mod.version) ? "" : " " + mod.version)
                + " • " + mod.sourceLabel()
                + (mod.downloads > 0 ? " • " + mod.downloads + " загрузок" : "");
            int y = this.listTop + (i - from) * ROW_HEIGHT;
            addRenderableWidget(Buttons.builder(UiText.literal(fit(line, this.rowWidth - 8)),
                    button -> confirmRemove(mod))
                .tooltip(UiText.literal("Нажмите, чтобы посмотреть детали и удалить мод"))
                .bounds(this.rowX, y, this.rowWidth, ROW_HEIGHT - 2).build());
        }

        int bottom = this.height - 26;
        int navWidth = 22;
        int navGap = 4;
        int backWidth = Math.min(110, Math.max(52, this.font.width("Назад") + 14));
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, backWidth, 20).build());

        int addWidth = Math.min(170, Math.max(76, this.font.width("Добавить мод") + 14));
        if (this.pageCount > 1) {
            int maxAdd = this.width - 16 - backWidth - (navWidth * 2 + navGap) - 8;
            if (maxAdd >= 48 && addWidth > maxAdd) {
                addWidth = maxAdd;
            }
        }
        int addX = this.width - 8 - addWidth;
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Добавить мод", addWidth - 8)),
                button -> ScreenUtil.setScreen(new SafeModSearchScreen(this, this.state, this.publication)))
            .tooltip(UiText.literal("Поиск в Modrinth и CurseForge, только моды с 5000+ загрузок"))
            .bounds(addX, bottom, addWidth, 20).build());

        if (this.pageCount > 1) {
            int nextX = addX - 4 - navWidth;
            int prevX = nextX - navGap - navWidth;
            Button next = Buttons.builder(UiText.literal("▶"), button -> {
                if (this.page + 1 < this.pageCount) {
                    this.page++;
                    this.rebuild();
                }
            }).bounds(nextX, bottom, navWidth, 20).build();
            next.active = this.page + 1 < this.pageCount;
            addRenderableWidget(next);
            Button prev = Buttons.builder(UiText.literal("◀"), button -> {
                if (this.page > 0) {
                    this.page--;
                    this.rebuild();
                }
            }).bounds(prevX, bottom, navWidth, 20).build();
            prev.active = this.page > 0;
            addRenderableWidget(prev);
        }
    }

    private void confirmRemove(SafePublication.Mod mod) {
        List<String> lines = new ArrayList<>();
        lines.add("Название: " + mod.displayName());
        lines.add("Источник: " + mod.sourceLabel());
        lines.add("Версия: " + text(mod.version));
        lines.add("Файл: " + text(mod.fileName));
        lines.add("Загрузок: " + mod.downloads);
        ScreenUtil.setScreen(new ConfirmScreen(this, "Удалить мод из публикации", lines,
            "Удалить", "Назад", () -> remove(mod), () -> ScreenUtil.setScreen(this)));
    }

    private void remove(SafePublication.Mod mod) {
        this.publication.mods.remove(mod);
        this.publication.updatedAt = java.time.Instant.now().toString();
        this.publication.normalize();
        String warning = persist();
        this.status = "Мод удалён: " + mod.displayName()
            + (warning == null ? "" : " • " + warning);
        this.statusColor = warning == null ? 0x55FF55 : 0xFFFF55;
        ScreenUtil.setScreen(this);
    }

    private String persist() {
        if (this.publication.id == null
            || !this.publication.id.matches("[a-z0-9][a-z0-9-]{1,63}")) {
            return "изменение сохранится после нажатия «Сохранить» в редакторе";
        }
        try {
            SafePublicationStore.save(PlatformHelper.getInstance().getGameDir(), this.publication);
            return null;
        } catch (Exception exception) {
            return "не удалось сохранить: " + message(exception);
        }
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, fit("МОДЫ ПУБЛИКАЦИИ", maxWidth),
            this.width / 2, 12, 0xFFFFFF);
        String info = "Всего: " + this.mods.size()
            + (this.pageCount > 1 ? " • страница " + (this.page + 1) + " из " + this.pageCount : "");
        graphics.centeredText(this.font, fit(info, maxWidth), this.width / 2, 26, 0xFFAAAAAA);
        if (this.mods.isEmpty()) {
            graphics.centeredText(this.font,
                fit("В публикации пока нет модов. Нажмите «Добавить мод».", maxWidth),
                this.width / 2, this.listTop + 8, 0xFFFF55);
        }
        if (!blank(this.status)) {
            int y = this.height - 48;
            for (String line : UiText.wrap(this.font, this.status, maxWidth)) {
                if (y + 10 > this.height - 28) {
                    return;
                }
                graphics.centeredText(this.font, line, this.width / 2, y, this.statusColor);
                y += 10;
            }
        }
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    private static String text(String value) {
        return blank(value) ? "нет" : value;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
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
