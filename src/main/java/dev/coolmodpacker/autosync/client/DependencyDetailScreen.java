package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.DependencyGraph;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
//? if >=1.21.11 {
import net.minecraft.client.input.MouseButtonEvent;
//?}

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Full-screen read-only details for narrow windows. It shares the line
 * builder with the wide side panel, follows node and topic links, and can
 * open the existing mod card or return to the dependency tree.
 */
public class DependencyDetailScreen extends BaseScreen {

    private static final int BODY_TOP = 48;
    private static final int LINE_HEIGHT = 11;

    private static final class Hit {
        final int x1;
        final int y1;
        final int x2;
        final int y2;
        final String kind;
        final String value;

        Hit(int x1, int y1, int x2, int y2, String kind, String value) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.kind = kind;
            this.value = value;
        }

        boolean contains(double x, double y) {
            return x >= this.x1 && x < this.x2 && y >= this.y1 && y < this.y2;
        }
    }

    private final DependencyTreeScreen treeScreen;
    private final DependencyGraph graph;
    private String nodeKey;
    private String topicKey;
    private int page;
    private Button previousButton;
    private Button nextButton;
    private final List<Hit> hits = new ArrayList<>();

    private String cacheKey = "";
    private int cacheWidth = -1;
    private List<DependencyDetails.Line> lines = Collections.emptyList();

    public DependencyDetailScreen(DependencyTreeScreen treeScreen, DependencyGraph graph,
                                  String nodeKey, String topicKey) {
        super(UiText.literal("Детали зависимости"));
        this.treeScreen = treeScreen;
        this.graph = graph;
        this.nodeKey = nodeKey;
        this.topicKey = topicKey;
    }

    private DependencyGraph.Topic findTopic(String key) {
        if (key == null) {
            return null;
        }
        for (DependencyGraph.Topic topic : this.graph.topics()) {
            if (topic.key.equals(key)) {
                return topic;
            }
        }
        return null;
    }

    private void ensureLines() {
        String key = this.topicKey != null ? "t:" + this.topicKey
            : (this.nodeKey != null ? "n:" + this.nodeKey : "");
        int width = Math.max(80, this.width - 24);
        if (key.equals(this.cacheKey) && width == this.cacheWidth) {
            return;
        }
        this.cacheKey = key;
        this.cacheWidth = width;
        DependencyGraph.Node node = this.nodeKey == null ? null : this.graph.node(this.nodeKey);
        DependencyGraph.Topic topic = this.topicKey == null ? null : findTopic(this.topicKey);
        if (node == null && topic == null) {
            this.lines = Collections.emptyList();
        } else {
            this.lines = DependencyDetails.build(this.graph, node, topic, this.font, width);
        }
    }

    private int bodyBottom() {
        return Math.max(BODY_TOP + LINE_HEIGHT, this.height - 65);
    }

    private int pageSize() {
        return Math.max(1, (bodyBottom() - BODY_TOP) / LINE_HEIGHT);
    }

    private int pageCount() {
        return Math.max(1, (this.lines.size() + pageSize() - 1) / pageSize());
    }

    @Override
    protected void init() {
        ensureLines();
        int pages = pageCount();
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        int bottomY = this.height - 26;
        int backW = Math.min(90, Math.max(56, this.font.width("Назад") + 16));
        this.addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Назад", backW - 8)),
                button -> ScreenUtil.setScreen(this.treeScreen))
            .bounds(8, bottomY, backW, 20).build());

        int x = 8 + backW + 4;
        int available = Math.max(60, this.width - 8 - x);
        int actionW = Math.max(36, (available - 4) / 2);
        this.addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Показать в дереве", actionW - 8)),
                button -> showInTree())
            .bounds(x, bottomY, actionW, 20).build());
        DependencyGraph.Node node = this.nodeKey == null ? null : this.graph.node(this.nodeKey);
        boolean canOpenCard = node != null && node.mod != null;
        Button card = Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Карточка мода", actionW - 8)),
                button -> openCard())
            .bounds(x + actionW + 4, bottomY, actionW, 20).build();
        card.active = canOpenCard;
        this.addRenderableWidget(card);

        this.previousButton = null;
        this.nextButton = null;
        if (pages > 1) {
            int navY = this.height - 48;
            int navW = Math.min(120, Math.max(40, (this.width - 24 - 4) / 2));
            int left = this.width / 2 - navW - 2;
            this.previousButton = Buttons.builder(UiText.literal("◀"), button -> {
                if (this.page > 0) {
                    this.page--;
                    this.rebuild();
                }
            }).bounds(left, navY, navW, 18).build();
            this.previousButton.active = this.page > 0;
            this.addRenderableWidget(this.previousButton);
            this.nextButton = Buttons.builder(UiText.literal("▶"), button -> {
                if (this.page + 1 < pageCount()) {
                    this.page++;
                    this.rebuild();
                }
            }).bounds(left + navW + 4, navY, navW, 18).build();
            this.nextButton.active = this.page + 1 < pages;
            this.addRenderableWidget(this.nextButton);
        }
    }

    private void showInTree() {
        if (this.nodeKey != null) {
            this.treeScreen.focusNode(this.nodeKey);
        } else if (this.topicKey != null) {
            DependencyGraph.Topic topic = findTopic(this.topicKey);
            if (topic != null && !topic.nodes.isEmpty()) {
                this.treeScreen.focusNode(topic.nodes.get(0).key);
            } else {
                this.treeScreen.selectTopic(this.topicKey);
            }
        }
        ScreenUtil.setScreen(this.treeScreen);
    }

    private void openCard() {
        if (this.nodeKey == null) {
            return;
        }
        DependencyGraph.Node node = this.graph.node(this.nodeKey);
        if (node == null || node.mod == null) {
            return;
        }
        ScreenUtil.setScreen(new ModCardScreen(this, this.treeScreen.analysisResult(),
            this.treeScreen.legacyTree(), node.mod, this.treeScreen));
    }

    private void openNode(String key) {
        if (key == null || this.graph.node(key) == null) {
            return;
        }
        this.nodeKey = key;
        this.topicKey = null;
        this.page = 0;
        this.treeScreen.focusNode(key);
        this.rebuild();
    }

    private void openTopic(String key) {
        if (key == null || findTopic(key) == null) {
            return;
        }
        this.topicKey = key;
        this.nodeKey = null;
        this.page = 0;
        this.treeScreen.selectTopic(key);
        this.rebuild();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ensureLines();
        this.hits.clear();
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
        int maxWidth = Math.max(40, this.width - 16);
        graphics.centeredText(this.font, UiText.fit(this.font, "Детали зависимости", maxWidth),
            this.width / 2, 8, 0xFFFFFFFF);
        DependencyGraph.Node node = this.nodeKey == null ? null : this.graph.node(this.nodeKey);
        DependencyGraph.Topic topic = this.topicKey == null ? null : findTopic(this.topicKey);
        if (node == null && topic == null) {
            graphics.centeredText(this.font,
                UiText.fit(this.font, "Элемент не найден", maxWidth),
                this.width / 2, 24, DependencyDetails.COLOR_ERROR);
            return;
        }
        String heading;
        int headingColor;
        String sub;
        int subColor;
        if (topic != null) {
            heading = topic.title;
            headingColor = DependencyDetails.severityColor(topic);
            sub = "Связанная тема • " + topic.pill;
            subColor = DependencyDetails.severityColor(topic);
        } else {
            heading = DependencyGraph.displayName(node);
            headingColor = 0xFFFFFFFF;
            if (node.missing) {
                sub = "нет в mods" + (node.modId == null || node.modId.trim().isEmpty()
                    ? "" : " • " + node.modId.trim());
                subColor = DependencyDetails.COLOR_ERROR;
            } else {
                sub = (node.modId == null || node.modId.trim().isEmpty()
                    ? "нет modId" : node.modId.trim())
                    + (node.version == null || node.version.trim().isEmpty()
                        ? "" : " • " + node.version.trim())
                    + " • " + node.statusText;
                subColor = DependencyDetails.statusColor(node.status);
            }
        }
        graphics.centeredText(this.font, UiText.fit(this.font, heading, maxWidth),
            this.width / 2, 20, headingColor);
        graphics.centeredText(this.font, UiText.fit(this.font, sub, maxWidth),
            this.width / 2, 31, subColor);
        graphics.fill(8, 43, this.width - 8, 44, 0xFF3A434F);

        int size = pageSize();
        int from = this.page * size;
        int to = Math.min(this.lines.size(), from + size);
        int y = BODY_TOP;
        for (int i = from; i < to; i++) {
            DependencyDetails.Line line = this.lines.get(i);
            boolean clickable = line.nodeKey != null || line.topicKey != null;
            boolean hovered = clickable && mouseX >= 8 && mouseX < this.width - 8
                && mouseY >= y - 1 && mouseY < y + LINE_HEIGHT - 1;
            if (hovered) {
                graphics.fill(8, y - 1, this.width - 8, y + LINE_HEIGHT - 1, 0x33FFFFFF);
            }
            graphics.text(this.font, line.text, 12, y, line.color, false);
            if (line.nodeKey != null) {
                this.hits.add(new Hit(8, y - 1, this.width - 8, y + LINE_HEIGHT - 1,
                    "node", line.nodeKey));
            } else if (line.topicKey != null) {
                this.hits.add(new Hit(8, y - 1, this.width - 8, y + LINE_HEIGHT - 1,
                    "topic", line.topicKey));
            }
            y += LINE_HEIGHT;
        }
        if (this.lines.isEmpty()) {
            graphics.centeredText(this.font,
                UiText.fit(this.font, "Нет данных", maxWidth),
                this.width / 2, BODY_TOP, DependencyDetails.COLOR_MUTED);
        }
        if (pages > 1) {
            String info = "Страница " + (this.page + 1) + " из " + pages
                + " • строк: " + this.lines.size();
            graphics.centeredText(this.font, UiText.fit(this.font, info, maxWidth),
                this.width / 2, this.height - 61, 0xFFAAAAAA);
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
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (!hit.contains(mouseX, mouseY)) {
                continue;
            }
            if ("node".equals(hit.kind)) {
                openNode(hit.value);
                return true;
            }
            if ("topic".equals(hit.kind)) {
                openTopic(hit.value);
                return true;
            }
        }
        return false;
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
