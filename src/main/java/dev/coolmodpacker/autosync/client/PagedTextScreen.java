package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Paginated, pixel-wrapped text screen used for release notes and the full
 * list of unverified mod reasons. The Back button always sits in the lower
 * left corner like on other screens.
 */
public class PagedTextScreen extends BaseScreen {

    private final Screen parent;
    private final String heading;
    private final List<String> source;
    private final List<String> lines = new ArrayList<>();
    private int page;
    private int pageSize = 1;
    private int pageCount = 1;

    public PagedTextScreen(Screen parent, String heading, List<String> source) {
        super(UiText.literal(heading == null ? "" : heading));
        this.parent = parent;
        this.heading = heading == null ? "" : heading;
        this.source = source == null ? new ArrayList<>() : new ArrayList<>(source);
    }

    @Override
    protected void init() {
        int maxTextWidth = Math.max(80, this.width - 40);
        List<String> wrapped = new ArrayList<>();
        for (String item : this.source) {
            if (item == null || item.trim().isEmpty()) {
                wrapped.add("");
                continue;
            }
            List<String> parts = UiText.wrap(this.font, item, maxTextWidth);
            if (parts.isEmpty()) {
                wrapped.add("");
            } else {
                wrapped.addAll(parts);
            }
        }
        this.lines.clear();
        this.lines.addAll(wrapped);
        int top = 46;
        int bottom = this.height - 68;
        int lineHeight = 11;
        this.pageSize = Math.max(1, (bottom - top) / lineHeight);
        this.pageCount = Math.max(1, (this.lines.size() + this.pageSize - 1) / this.pageSize);
        if (this.page >= this.pageCount) {
            this.page = this.pageCount - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        int gap = 4;
        int navWidth = Math.min(110, (this.width - 24 - gap) / 2);
        int navY = this.height - 52;
        Button prev = Buttons.builder(UiText.literal(UiText.fit(this.font, "◀ Назад", navWidth - 8)),
            button -> {
                if (this.page > 0) {
                    this.page--;
                    this.rebuild();
                }
            }).bounds(this.width / 2 - navWidth - gap / 2, navY, navWidth, 18).build();
        prev.active = this.page > 0;
        addRenderableWidget(prev);
        Button next = Buttons.builder(UiText.literal(UiText.fit(this.font, "Далее ▶", navWidth - 8)),
            button -> {
                if (this.page + 1 < this.pageCount) {
                    this.page++;
                    this.rebuild();
                }
            }).bounds(this.width / 2 + gap / 2, navY, navWidth, 18).build();
        next.active = this.page + 1 < this.pageCount;
        addRenderableWidget(next);
        int backWidth = buttonWidth("Назад", 110);
        addRenderableWidget(Buttons.builder(UiText.literal(UiText.fit(this.font, "Назад", backWidth - 8)),
            button -> ScreenUtil.setScreen(this.parent))
            .bounds(10, this.height - 28, backWidth, 20).build());
    }

    private int buttonWidth(String label, int max) {
        return Math.min(max, Math.max(60, this.font.width(label) + 14));
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 32);
        String title = UiText.fit(this.font, this.heading, maxWidth);
        graphics.centeredText(this.font, title, this.width / 2, 14, 0xFFFFFF);
        int width = Math.max(80, this.width - 40);
        int x = this.width / 2 - width / 2;
        int top = 46;
        int lineHeight = 11;
        int from = this.page * this.pageSize;
        int to = Math.min(this.lines.size(), from + this.pageSize);
        int y = top;
        for (int i = from; i < to; i++) {
            String line = this.lines.get(i);
            graphics.text(this.font, UiText.fit(this.font, line, width), x, y, 0xDDDDDD, false);
            y += lineHeight;
        }
        if (this.lines.isEmpty()) {
            graphics.text(this.font, UiText.fit(this.font, "Нет данных.", width), x, top,
                0xAAAAAA, false);
        }
        if (this.pageCount > 1) {
            String info = "Страница " + (this.page + 1) + " из " + this.pageCount
                + " • всего строк: " + this.lines.size();
            graphics.centeredText(this.font, UiText.fit(this.font, info, this.width - 20),
                this.width / 2, this.height - 66, 0xAAAAAA);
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
}
