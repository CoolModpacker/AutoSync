package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.DependencyGraph;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
//? if >=1.21.11 {
import net.minecraft.client.input.MouseButtonEvent;
//?}

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compact searchable list for choosing between the whole forest and one mod
 * as the visible root of the dependency tree. Only navigates the read-only
 * graph and never changes files or the analysis result.
 */
public class DependencyRootPickerScreen extends BaseScreen {

    private static final int ROW_HEIGHT = 22;

    private static final class Choice {
        final String rootKey;
        final String title;
        final String subtitle;
        final int color;

        Choice(String rootKey, String title, String subtitle, int color) {
            this.rootKey = rootKey;
            this.title = title;
            this.subtitle = subtitle;
            this.color = color;
        }
    }

    private final DependencyTreeScreen treeScreen;
    private final DependencyGraph graph;
    private final List<Choice> choices = new ArrayList<>();
    private EditBox queryBox;
    private String query = "";
    private int page;
    private int listTop;
    private int listBottom;
    private Button previousButton;
    private Button nextButton;

    public DependencyRootPickerScreen(DependencyTreeScreen treeScreen, DependencyGraph graph,
                                      String currentRootKey) {
        super(UiText.literal("Выбор корня"));
        this.treeScreen = treeScreen;
        this.graph = graph;
        if (graph != null) {
            int roots = graph.forestRoots().size();
            int mods = graph.installedNodes().size();
            this.choices.add(new Choice(null, "Лес • все корни",
                "Корней: " + roots + " • модов: " + mods, DependencyDetails.COLOR_ACCENT));
            for (DependencyGraph.Node node : graph.installedNodes()) {
                String id = node.modId == null || node.modId.trim().isEmpty()
                    ? "без modId" : node.modId;
                String version = node.version == null || node.version.trim().isEmpty()
                    ? "версия не указана" : node.version;
                int color = node.key.equals(currentRootKey) ? DependencyDetails.COLOR_ACCENT
                    : DependencyDetails.statusColor(node.status);
                this.choices.add(new Choice(node.key, DependencyGraph.displayName(node),
                    id + " • " + version + " • " + node.statusText, color));
            }
        }
    }

    @Override
    protected void init() {
        this.listTop = 66;
        this.listBottom = Math.max(this.listTop + ROW_HEIGHT, this.height - 34);
        int margin = 10;
        this.queryBox = new EditBox(this.font, margin, 38, Math.max(80, this.width - margin * 2),
            20, UiText.literal("Поиск корня"));
        this.queryBox.setMaxLength(160);
        this.queryBox.setValue(this.query);
        EditBoxes.hint(this.queryBox, UiText.literal("Название мода или modId"));
        this.addRenderableWidget(this.queryBox);

        int bottom = this.height - 26;
        int backWidth = Math.min(110, Math.max(64, this.font.width("Назад") + 16));
        this.addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.treeScreen))
            .bounds(8, bottom, backWidth, 20).build());

        int navWidth = 28;
        int nextX = this.width - 8 - navWidth;
        this.nextButton = Buttons.builder(UiText.literal("▶"), button -> {
            syncQuery();
            if (this.page + 1 < pageCount()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(nextX, bottom, navWidth, 20).build();
        this.addRenderableWidget(this.nextButton);
        this.previousButton = Buttons.builder(UiText.literal("◀"), button -> {
            syncQuery();
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(nextX - 4 - navWidth, bottom, navWidth, 20).build();
        this.addRenderableWidget(this.previousButton);

        if (this.page >= pageCount()) {
            this.page = Math.max(0, pageCount() - 1);
        }
        updateNav();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private void syncQuery() {
        String current = this.queryBox == null ? this.query : this.queryBox.getValue();
        String normalized = normalize(current);
        if (!normalized.equals(this.query)) {
            this.query = normalized;
            this.page = 0;
        }
    }

    private boolean matches(Choice choice) {
        if (this.query.isEmpty()) {
            return true;
        }
        return normalize(choice.title).contains(this.query)
            || normalize(choice.subtitle).contains(this.query);
    }

    private List<Choice> filtered() {
        List<Choice> result = new ArrayList<>();
        for (Choice choice : this.choices) {
            if (matches(choice)) {
                result.add(choice);
            }
        }
        return result;
    }

    private int pageSize() {
        return Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
    }

    private int pageCount() {
        int size = pageSize();
        return Math.max(1, (filtered().size() + size - 1) / size);
    }

    private void updateNav() {
        int pages = pageCount();
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        if (this.previousButton != null) {
            this.previousButton.active = this.page > 0;
        }
        if (this.nextButton != null) {
            this.nextButton.active = this.page + 1 < pages;
        }
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        syncQuery();
        updateNav();
        List<Choice> entries = filtered();
        int pages = Math.max(1, (entries.size() + pageSize() - 1) / pageSize());
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        String title = UiText.fit(this.font, "Выбор корня дерева",
            Math.max(40, this.width - 20));
        graphics.centeredText(this.font, title, this.width / 2, 10, 0xFFFFFFFF);
        String subtitle = UiText.fit(this.font,
            "Лес показывает все корни, мод - только его ветку",
            Math.max(40, this.width - 20));
        graphics.centeredText(this.font, subtitle, this.width / 2, 23, 0xFFAAAAAA);

        int size = pageSize();
        int from = this.page * size;
        int to = Math.min(entries.size(), from + size);
        int x = 8;
        int width = Math.max(80, this.width - 16);
        for (int i = from; i < to; i++) {
            Choice choice = entries.get(i);
            int y = this.listTop + (i - from) * ROW_HEIGHT;
            boolean hovered = mouseX >= x && mouseX <= x + width
                && mouseY >= y && mouseY < y + ROW_HEIGHT;
            boolean current = choice.rootKey == null
                ? this.treeScreen.currentRootKey() == null
                : choice.rootKey.equals(this.treeScreen.currentRootKey());
            if (hovered) {
                graphics.fill(x, y, x + width, y + ROW_HEIGHT - 1, 0x44FFFFFF);
            } else if (current) {
                graphics.fill(x, y, x + width, y + ROW_HEIGHT - 1, 0x443366AA);
            }
            String line1 = UiText.fit(this.font,
                (current ? "• " : "") + choice.title, width - 10);
            String line2 = UiText.fit(this.font, choice.subtitle, width - 10);
            graphics.text(this.font, line1, x + 5, y + 2, 0xFFFFFFFF, false);
            graphics.text(this.font, line2, x + 5, y + 12, choice.color, false);
        }
        if (entries.isEmpty()) {
            String empty = UiText.fit(this.font,
                "Ничего не найдено. Измените запрос.", width - 16);
            graphics.centeredText(this.font, empty, this.width / 2,
                this.listTop + 16, 0xFFAAAAAA);
        }
        if (pages > 1) {
            String info = UiText.fit(this.font,
                "Страница " + (this.page + 1) + " из " + pages,
                Math.max(40, this.width - 180));
            graphics.centeredText(this.font, info, this.width / 2,
                this.height - 21, 0xFFAAAAAA);
        }
    }

    //? if >=1.21.11 {
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        return handleClick(event.x(), event.y(), event.button());
    }
    //?} else {
    /*@Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        return handleClick(mouseX, mouseY, button);
    }
    *///?}

    private boolean handleClick(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        syncQuery();
        List<Choice> entries = filtered();
        int size = pageSize();
        if (mouseX < 8 || mouseX > this.width - 8 || mouseY < this.listTop
            || mouseY >= this.listBottom) {
            return false;
        }
        int row = (int) ((mouseY - this.listTop) / ROW_HEIGHT);
        int index = this.page * size + row;
        if (index < 0 || index >= entries.size()) {
            return false;
        }
        Choice choice = entries.get(index);
        this.treeScreen.applyRoot(choice.rootKey, choice.rootKey);
        ScreenUtil.setScreen(this.treeScreen);
        return true;
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.treeScreen);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
