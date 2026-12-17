package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.DependencyGraph;
import dev.coolmodpacker.autosync.core.analyze.DependencyTree;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
//? if >=1.21.11 {
import net.minecraft.client.input.MouseButtonEvent;
//?}

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only dependency explorer built on {@link DependencyGraph}: a tree, a
 * simplified level schema and a grouped list share search, filters and a
 * detail panel. The screen only navigates the analysis result and never
 * changes files or installs missing dependencies.
 */
public class DependencyTreeScreen extends BaseScreen {

    private static final int ROW_H = 21;
    private static final int ROWS_TOP = 114;
    private static final int SEARCH_Y = 29;
    private static final int VIEW_Y = 51;
    private static final int FILTER_Y = 73;
    private static final int HEADER_Y = 101;
    private static final int SIDE_MARGIN = 8;
    private static final int WIDE_WIDTH = 720;

    private static final String REL_ROOT = "root";
    private static final String REL_REQUIRED = "required";
    private static final String REL_OPTIONAL = "optional";
    private static final String REL_CONFLICT = "conflict";
    private static final String REL_DEP_REQUIRED = "dep_required";
    private static final String REL_DEP_OPTIONAL = "dep_optional";

    private enum View {
        TREE("Дерево"), SCHEMA("Схема"), LIST("Список");

        final String label;

        View(String label) {
            this.label = label;
        }
    }

    private enum Filter {
        ALL("Все"), REQUIRED("Обязательные"), OPTIONAL("Опциональные"),
        PROBLEMS("Проблемы");

        final String label;

        Filter(String label) {
            this.label = label;
        }
    }

    private static final class TreeItem {
        enum Kind {
            NODE, GROUP, TOPIC
        }

        Kind kind;
        String key;
        String nodeKey;
        String topicKey;
        String groupKind;
        String title;
        String hint;
        String relation;
        String parentNodeKey;
        DependencyGraph.Node node;
        DependencyGraph.Edge edge;
        DependencyGraph.Topic topic;
        TreeItem parent;
        int level;
        boolean reference;
        boolean cycle;
        boolean isRoot;
        final List<TreeItem> children = new ArrayList<>();

        boolean expandable() {
            return !this.children.isEmpty();
        }
    }

    private static final class Row {
        final TreeItem item;
        final String section;
        final int depth;
        final List<Boolean> guides;
        final boolean last;

        Row(TreeItem item, String section, int depth, List<Boolean> guides, boolean last) {
            this.item = item;
            this.section = section;
            this.depth = depth;
            this.guides = guides;
            this.last = last;
        }
    }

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

    private static final class SchemaNode {
        final DependencyGraph.Node node;
        final int level;
        final int row;

        SchemaNode(DependencyGraph.Node node, int level, int row) {
            this.node = node;
            this.level = level;
            this.row = row;
        }
    }

    private static final class SchemaLayout {
        final List<Integer> levels = new ArrayList<>();
        final Map<String, SchemaNode> nodes = new LinkedHashMap<>();
        final List<Row> treeRows = new ArrayList<>();
        int rowsPerPage = 1;
        int columnsPerPage = 1;
        int columnPages = 1;
        int rowPages = 1;
        int visibleColumns = 1;
        int visibleRows = 1;
        int contentWidth = -1;
    }

    private final Screen parent;
    private final AnalysisResult result;
    private final DependencyGraph graph;
    private final DependencyTree legacyTree;

    private String rootKey;
    private String selectedNodeKey;
    private String selectedTopicKey;
    private View view = View.TREE;
    private Filter filter = Filter.ALL;
    private String rawQuery = "";
    private String query = "";
    private final Set<String> expanded = new HashSet<>();
    private final Set<String> forcedCollapsed = new HashSet<>();
    private boolean needsDefaultExpand = true;

    private EditBox searchBox;
    private Button previousButton;
    private Button nextButton;

    private int treePage;
    private int listPage;
    private int schemaColumnPage;
    private int schemaRowPage;
    private int detailPage;

    private final List<TreeItem> modelRoots = new ArrayList<>();
    private final Map<String, TreeItem> canonicalByNodeKey = new HashMap<>();
    private final Map<TreeItem, TreeItem> parentMap = new IdentityHashMap<>();
    private final List<TreeItem> canonicalItems = new ArrayList<>();
    private int allCount;
    private int requiredCount;
    private int optionalCount;
    private int problemCount;
    private boolean modelDirty = true;
    private boolean treeRowsDirty = true;
    private boolean listRowsDirty = true;
    private boolean schemaDirty = true;

    private final List<Row> treeRows = new ArrayList<>();
    private final List<Row> listRows = new ArrayList<>();
    private SchemaLayout schemaLayout;
    private final List<Hit> hits = new ArrayList<>();

    private String detailCacheKey = "";
    private int detailCacheWidth = -1;
    private List<DependencyDetails.Line> detailLines = Collections.emptyList();
    private int detailLineCount;

    public DependencyTreeScreen(Screen parent, AnalysisResult result) {
        super(UiText.literal("Дерево зависимостей"));
        this.parent = parent;
        this.result = result == null ? new AnalysisResult() : result;
        this.graph = DependencyGraph.build(this.result);
        this.legacyTree = DependencyTree.build(this.result);
    }

    public AnalysisResult analysisResult() {
        return this.result;
    }

    public String currentRootKey() {
        return this.rootKey;
    }

    public DependencyGraph graph() {
        return this.graph;
    }

    public DependencyTree legacyTree() {
        return this.legacyTree;
    }

    public void applyRoot(String newRootKey, String focusKey) {
        this.rootKey = normalizeRootKey(newRootKey);
        this.selectedNodeKey = null;
        this.selectedTopicKey = null;
        this.expanded.clear();
        this.forcedCollapsed.clear();
        this.needsDefaultExpand = true;
        this.treePage = 0;
        this.listPage = 0;
        this.schemaColumnPage = 0;
        this.schemaRowPage = 0;
        this.detailPage = 0;
        clearSearchAndFilter();
        invalidateModel();
        ensureModel();
        if (focusKey != null && this.graph.node(focusKey) != null) {
            revealNodeInternal(focusKey);
        } else {
            selectDefaultIfNeeded();
        }
        if (ScreenUtil.currentScreen() == this) {
            this.rebuild();
        }
    }

    public void focusNode(String nodeKey) {
        if (nodeKey == null || this.graph.node(nodeKey) == null) {
            return;
        }
        this.view = View.TREE;
        clearSearchAndFilter();
        revealNodeInternal(nodeKey);
        invalidateRows();
        if (ScreenUtil.currentScreen() == this) {
            this.rebuild();
        }
    }

    public void focusMod(AnalysisResult.ModInfo mod) {
        if (mod == null) {
            return;
        }
        String key = findModNodeKey(mod);
        if (key != null) {
            focusNode(key);
        }
    }

    private String findModNodeKey(AnalysisResult.ModInfo mod) {
        if (mod == null) {
            return null;
        }
        String fileKey = normalize(mod.file);
        String idKey = normalize(mod.modId);
        for (DependencyGraph.Node node : this.graph.installedNodes()) {
            if (fileKey != null && fileKey.equals(normalize(node.file))) {
                return node.key;
            }
        }
        if (idKey != null) {
            for (DependencyGraph.Node node : this.graph.installedNodes()) {
                if (idKey.equals(normalize(node.modId))) {
                    return node.key;
                }
            }
        }
        return null;
    }

    private String normalizeRootKey(String key) {
        if (key == null) {
            return null;
        }
        DependencyGraph.Node node = this.graph.node(key);
        if (node == null || node.missing) {
            return null;
        }
        return node.key;
    }

    private void invalidateModel() {
        this.modelDirty = true;
        this.treeRowsDirty = true;
        this.listRowsDirty = true;
        this.schemaDirty = true;
    }

    private void invalidateRows() {
        this.treeRowsDirty = true;
        this.listRowsDirty = true;
        this.schemaDirty = true;
    }

    private void clearSearchAndFilter() {
        this.query = "";
        this.rawQuery = "";
        this.filter = Filter.ALL;
        this.forcedCollapsed.clear();
        if (this.searchBox != null) {
            this.searchBox.setValue("");
        }
        invalidateRows();
    }

    private void clearTreePageForNewSearch() {
        this.treePage = 0;
        this.listPage = 0;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private int rootButtonWidth() {
        return Math.min(150, Math.max(84, this.width / 3));
    }

    private int listBottom() {
        return Math.max(ROWS_TOP + ROW_H, this.height - 41);
    }

    private int bottomY() {
        return this.height - 26;
    }

    private int infoY() {
        return this.height - 37;
    }

    private boolean wideLayout() {
        return this.width >= WIDE_WIDTH;
    }

    private int panelWidth() {
        if (!wideLayout()) {
            return 0;
        }
        return Math.min(260, Math.max(210, this.width / 3));
    }

    private int contentWidth() {
        int panel = panelWidth();
        return this.width - SIDE_MARGIN * 2 - (panel > 0 ? panel + 8 : 0);
    }

    private int panelX() {
        return SIDE_MARGIN + contentWidth() + 8;
    }

    private int schemaBoxWidth(int contentWidth) {
        if (contentWidth >= 520) {
            return 132;
        }
        if (contentWidth >= 360) {
            return 112;
        }
        return Math.max(84, Math.min(contentWidth, 104));
    }

    private boolean schemaColumnsMode(int contentWidth) {
        return contentWidth >= 520;
    }

    @Override
    protected void init() {
        int margin = SIDE_MARGIN;
        int rootW = rootButtonWidth();
        int searchW = Math.max(40, this.width - margin * 2 - rootW - 4);
        this.searchBox = new EditBox(this.font, margin, SEARCH_Y, searchW, 18,
            UiText.literal("Поиск"));
        this.searchBox.setMaxLength(160);
        this.searchBox.setValue(this.rawQuery);
        EditBoxes.hint(this.searchBox, UiText.literal("Поиск: название мода или modId"));
        this.addRenderableWidget(this.searchBox);

        int bottom = bottomY();
        int backW = Math.min(100, Math.max(60, this.font.width("Назад") + 16));
        this.addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Назад", backW - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(margin, bottom, backW, 20).build());

        this.previousButton = null;
        this.nextButton = null;
        if (this.view == View.TREE || this.view == View.LIST) {
            int navW = 28;
            int nextX = this.width - margin - navW;
            int prevX = nextX - 4 - navW;
            this.nextButton = Buttons.builder(UiText.literal("▶"), button -> changePage(1))
                .bounds(nextX, bottom, navW, 20).build();
            this.addRenderableWidget(this.nextButton);
            this.previousButton = Buttons.builder(UiText.literal("◀"), button -> changePage(-1))
                .bounds(prevX, bottom, navW, 20).build();
            this.addRenderableWidget(this.previousButton);
        }
        ensureModel();
        ensureActiveRows();
        clampPages();
        updateNavButtons();
    }

    private void changePage(int delta) {
        if (this.view == View.TREE) {
            ensureTreeRows();
            int pages = treePageCount();
            int next = this.treePage + delta;
            if (next >= 0 && next < pages) {
                this.treePage = next;
            }
        } else if (this.view == View.LIST) {
            ensureListRows();
            int pages = listPageCount();
            int next = this.listPage + delta;
            if (next >= 0 && next < pages) {
                this.listPage = next;
            }
        }
        this.rebuild();
    }

    private void syncQuery() {
        if (this.searchBox == null) {
            return;
        }
        String value = this.searchBox.getValue();
        this.rawQuery = value == null ? "" : value;
        String normalized = this.rawQuery.trim().toLowerCase(Locale.ROOT);
        if (!normalized.equals(this.query)) {
            this.query = normalized;
            this.treePage = 0;
            this.listPage = 0;
            this.forcedCollapsed.clear();
            invalidateRows();
        }
    }

    private void ensureActiveRows() {
        ensureModel();
        if (this.view == View.TREE) {
            ensureTreeRows();
        } else if (this.view == View.LIST) {
            ensureListRows();
        } else {
            ensureSchemaLayout();
        }
    }

    private void clampPages() {
        if (this.view == View.TREE) {
            ensureTreeRows();
            int pages = treePageCount();
            if (this.treePage >= pages) {
                this.treePage = pages - 1;
            }
            if (this.treePage < 0) {
                this.treePage = 0;
            }
        } else if (this.view == View.LIST) {
            ensureListRows();
            int pages = listPageCount();
            if (this.listPage >= pages) {
                this.listPage = pages - 1;
            }
            if (this.listPage < 0) {
                this.listPage = 0;
            }
        } else {
            SchemaLayout layout = ensureSchemaLayout();
            if (layout != null) {
                if (this.schemaColumnPage >= layout.columnPages) {
                    this.schemaColumnPage = layout.columnPages - 1;
                }
                if (this.schemaColumnPage < 0) {
                    this.schemaColumnPage = 0;
                }
                if (this.schemaRowPage >= layout.rowPages) {
                    this.schemaRowPage = layout.rowPages - 1;
                }
                if (this.schemaRowPage < 0) {
                    this.schemaRowPage = 0;
                }
            }
        }
    }

    private void updateNavButtons() {
        if (this.previousButton == null || this.nextButton == null) {
            return;
        }
        if (this.view == View.TREE) {
            ensureTreeRows();
            int pages = treePageCount();
            this.previousButton.active = this.treePage > 0;
            this.nextButton.active = this.treePage + 1 < pages;
        } else if (this.view == View.LIST) {
            ensureListRows();
            int pages = listPageCount();
            this.previousButton.active = this.listPage > 0;
            this.nextButton.active = this.listPage + 1 < pages;
        }
    }

    private static final class Link {
        final DependencyGraph.Node target;
        final DependencyGraph.Edge edge;
        final String relation;

        Link(DependencyGraph.Node target, DependencyGraph.Edge edge, String relation) {
            this.target = target;
            this.edge = edge;
            this.relation = relation;
        }
    }

    private void ensureModel() {
        if (!this.modelDirty) {
            return;
        }
        this.modelDirty = false;
        rebuildModel();
        this.treeRowsDirty = true;
        this.listRowsDirty = true;
        this.schemaDirty = true;
    }

    private void rebuildModel() {
        this.modelRoots.clear();
        this.canonicalByNodeKey.clear();
        this.parentMap.clear();
        this.canonicalItems.clear();
        this.schemaLayout = null;
        Set<String> path = new HashSet<>();
        if (this.rootKey != null) {
            DependencyGraph.Node root = this.graph.node(this.rootKey);
            if (root == null || root.missing) {
                this.rootKey = null;
            } else {
                TreeItem item = buildNode(root, REL_ROOT, null, true, 0, path);
                if (item != null) {
                    this.modelRoots.add(item);
                }
            }
        }
        if (this.rootKey == null) {
            for (DependencyGraph.Node root : this.graph.forestRoots()) {
                TreeItem item = buildNode(root, REL_ROOT, null, true, 0, path);
                if (item != null) {
                    this.modelRoots.add(item);
                }
            }
        }
        computeCounts();
        if (this.selectedNodeKey != null && !this.canonicalByNodeKey.containsKey(this.selectedNodeKey)) {
            this.selectedNodeKey = null;
        }
        if (this.selectedTopicKey != null) {
            DependencyGraph.Topic topic = findTopic(this.selectedTopicKey);
            if (topic == null) {
                this.selectedTopicKey = null;
            }
        }
        if (this.needsDefaultExpand) {
            this.expanded.clear();
            for (TreeItem root : this.modelRoots) {
                if (root.expandable()) {
                    this.expanded.add(root.key);
                }
                for (TreeItem group : root.children) {
                    if (group.kind == TreeItem.Kind.GROUP && group.expandable()) {
                        this.expanded.add(group.key);
                    }
                }
            }
            this.needsDefaultExpand = false;
        }
        selectDefaultIfNeeded();
    }

    private TreeItem buildNode(DependencyGraph.Node node, String relation,
                               DependencyGraph.Edge edge, boolean isRoot, int level,
                               Set<String> path) {
        if (node == null) {
            return null;
        }
        TreeItem existing = this.canonicalByNodeKey.get(node.key);
        if (existing != null) {
            TreeItem ref = new TreeItem();
            ref.kind = TreeItem.Kind.NODE;
            ref.key = node.key;
            ref.nodeKey = node.key;
            ref.node = node;
            ref.relation = relation;
            ref.edge = edge;
            ref.reference = true;
            ref.cycle = path.contains(node.key);
            ref.level = level;
            return ref;
        }
        TreeItem item = new TreeItem();
        item.kind = TreeItem.Kind.NODE;
        item.key = node.key;
        item.nodeKey = node.key;
        item.node = node;
        item.relation = relation;
        item.edge = edge;
        item.isRoot = isRoot;
        item.level = level;
        this.canonicalByNodeKey.put(node.key, item);
        this.canonicalItems.add(item);
        path.add(node.key);

        List<DependencyGraph.Edge> required = new ArrayList<>();
        List<DependencyGraph.Edge> optional = new ArrayList<>();
        List<DependencyGraph.Edge> conflictOut = new ArrayList<>();
        for (DependencyGraph.Edge outgoing : node.dependencies()) {
            if (outgoing.type == DependencyGraph.EdgeType.REQUIRED) {
                required.add(outgoing);
            } else if (outgoing.type == DependencyGraph.EdgeType.OPTIONAL) {
                optional.add(outgoing);
            } else if (outgoing.type == DependencyGraph.EdgeType.CONFLICT) {
                conflictOut.add(outgoing);
            }
        }
        sortEdges(required, false);
        sortEdges(optional, false);
        sortEdges(conflictOut, false);
        List<Link> links = new ArrayList<>();
        for (DependencyGraph.Edge outgoing : required) {
            links.add(new Link(outgoing.to, outgoing, REL_REQUIRED));
        }
        addGroup(item, "req", "Обязательные зависимости",
            "Нужны для работы этого мода", links, path);

        links = new ArrayList<>();
        for (DependencyGraph.Edge outgoing : optional) {
            links.add(new Link(outgoing.to, outgoing, REL_OPTIONAL));
        }
        addGroup(item, "opt", "Опциональные связи",
            "Не блокируют работу, если отсутствуют", links, path);

        List<DependencyGraph.Edge> conflictIn = new ArrayList<>();
        if (isRoot) {
            for (DependencyGraph.Edge incoming : node.dependents()) {
                if (incoming.type == DependencyGraph.EdgeType.CONFLICT) {
                    conflictIn.add(incoming);
                }
            }
            sortEdges(conflictIn, true);
        }
        links = new ArrayList<>();
        for (DependencyGraph.Edge outgoing : conflictOut) {
            links.add(new Link(outgoing.to, outgoing, REL_CONFLICT));
        }
        for (DependencyGraph.Edge incoming : conflictIn) {
            if (incoming.from != null && !incoming.from.missing) {
                links.add(new Link(incoming.from, incoming, REL_CONFLICT));
            }
        }
        addGroup(item, "conflict", "Конфликты",
            "Несовместимые моды и объявленные конфликты", links, path);

        if (isRoot) {
            List<DependencyGraph.Edge> dependentEdges = new ArrayList<>();
            for (DependencyGraph.Edge incoming : node.dependents()) {
                if (incoming.from == null || incoming.from.missing
                    || incoming.from.key.equals(node.key)) {
                    continue;
                }
                if (incoming.type == DependencyGraph.EdgeType.REQUIRED
                    || incoming.type == DependencyGraph.EdgeType.OPTIONAL) {
                    dependentEdges.add(incoming);
                }
            }
            sortEdges(dependentEdges, true);
            links = new ArrayList<>();
            for (DependencyGraph.Edge incoming : dependentEdges) {
                String rel = incoming.type == DependencyGraph.EdgeType.OPTIONAL
                    ? REL_DEP_OPTIONAL : REL_DEP_REQUIRED;
                links.add(new Link(incoming.from, incoming, rel));
            }
            addGroup(item, "dependents", "Зависимые моды",
                "Моды, которые используют этот мод", links, path);
        }
        addTopicGroup(item);
        path.remove(node.key);
        return item;
    }

    private void sortEdges(List<DependencyGraph.Edge> edges, final boolean reverse) {
        Collections.sort(edges, new Comparator<DependencyGraph.Edge>() {
            @Override
            public int compare(DependencyGraph.Edge first, DependencyGraph.Edge second) {
                DependencyGraph.Node left = reverse ? first.from : first.to;
                DependencyGraph.Node right = reverse ? second.from : second.to;
                int byName = DependencyGraph.displayName(left)
                    .compareToIgnoreCase(DependencyGraph.displayName(right));
                if (byName != 0) {
                    return byName;
                }
                return DependencyGraph.displayName(right)
                    .compareToIgnoreCase(DependencyGraph.displayName(left));
            }
        });
    }

    private void addGroup(TreeItem parent, String kind, String title, String hint,
                          List<Link> links, Set<String> path) {
        if (links == null || links.isEmpty()) {
            return;
        }
        TreeItem group = new TreeItem();
        group.kind = TreeItem.Kind.GROUP;
        group.key = "group:" + parent.key + ":" + kind;
        group.nodeKey = parent.nodeKey;
        group.groupKind = kind;
        group.title = title;
        group.hint = hint;
        group.level = parent.level;
        parent.children.add(group);
        this.parentMap.put(group, parent);
        Set<String> seen = new LinkedHashSet<>();
        for (Link link : links) {
            if (link.target == null || !seen.add(link.target.key)) {
                continue;
            }
            TreeItem child = buildNode(link.target, link.relation, link.edge, false,
                parent.level + 1, path);
            if (child == null) {
                continue;
            }
            child.parentNodeKey = parent.nodeKey;
            group.children.add(child);
            this.parentMap.put(child, group);
        }
        if (group.children.isEmpty()) {
            parent.children.remove(group);
            this.parentMap.remove(group);
        }
    }

    private void addTopicGroup(TreeItem parent) {
        if (parent.node == null) {
            return;
        }
        List<DependencyGraph.Topic> topics = parent.node.topics();
        if (topics.isEmpty()) {
            return;
        }
        TreeItem group = new TreeItem();
        group.kind = TreeItem.Kind.GROUP;
        group.key = "group:" + parent.key + ":topics";
        group.nodeKey = parent.nodeKey;
        group.groupKind = "topics";
        group.title = "Связанные темы";
        group.hint = "Проблемы, общие зависимости и циклы";
        group.level = parent.level;
        parent.children.add(group);
        this.parentMap.put(group, parent);
        for (DependencyGraph.Topic topic : topics) {
            TreeItem child = new TreeItem();
            child.kind = TreeItem.Kind.TOPIC;
            child.key = "topic:" + topic.key;
            child.nodeKey = parent.nodeKey;
            child.topicKey = topic.key;
            child.topic = topic;
            child.title = topic.title;
            child.relation = "topic";
            child.level = parent.level + 1;
            child.parentNodeKey = parent.nodeKey;
            group.children.add(child);
            this.parentMap.put(child, group);
        }
    }

    private void computeCounts() {
        this.allCount = this.canonicalItems.size();
        this.requiredCount = 0;
        this.optionalCount = 0;
        this.problemCount = 0;
        for (TreeItem item : this.canonicalItems) {
            if (REL_REQUIRED.equals(item.relation) || REL_DEP_REQUIRED.equals(item.relation)) {
                this.requiredCount++;
            } else if (REL_OPTIONAL.equals(item.relation)
                || REL_DEP_OPTIONAL.equals(item.relation)) {
                this.optionalCount++;
            }
            if (item.node != null && (item.node.hasProblem() || item.node.inCycle)) {
                this.problemCount++;
            }
        }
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

    private void selectDefaultIfNeeded() {
        if (this.selectedNodeKey != null || this.selectedTopicKey != null) {
            return;
        }
        TreeItem root = null;
        if (this.rootKey != null) {
            root = this.canonicalByNodeKey.get(this.rootKey);
        } else if (!this.modelRoots.isEmpty()) {
            root = this.modelRoots.get(0);
        }
        if (root == null && !this.canonicalItems.isEmpty()) {
            root = this.canonicalItems.get(0);
        }
        if (root != null) {
            this.selectedNodeKey = root.nodeKey;
        }
    }

    private void revealNodeInternal(String nodeKey) {
        DependencyGraph.Node target = this.graph.node(nodeKey);
        if (target == null) {
            return;
        }
        ensureModel();
        if (!this.canonicalByNodeKey.containsKey(nodeKey)) {
            String newRoot = null;
            if (!target.missing) {
                newRoot = target.key;
            } else {
                for (DependencyGraph.Edge edge : target.dependents()) {
                    if (edge.from != null && !edge.from.missing) {
                        newRoot = edge.from.key;
                        if (edge.type == DependencyGraph.EdgeType.REQUIRED) {
                            break;
                        }
                    }
                }
            }
            String normalized = normalizeRootKey(newRoot);
            if (normalized != null && !normalized.equals(this.rootKey)) {
                this.rootKey = normalized;
                this.expanded.clear();
                this.forcedCollapsed.clear();
                this.needsDefaultExpand = true;
                invalidateModel();
                ensureModel();
            } else if (this.rootKey != null && this.rootKey.equals(nodeKey)) {
                // Root already matches; model should contain it.
            }
        }
        TreeItem item = this.canonicalByNodeKey.get(nodeKey);
        if (item == null) {
            return;
        }
        expandAncestors(item);
        this.treeRowsDirty = true;
        ensureTreeRows();
        int index = canonicalRowIndex(nodeKey);
        if (index < 0) {
            clearSearchAndFilter();
            this.treeRowsDirty = true;
            ensureTreeRows();
            index = canonicalRowIndex(nodeKey);
        }
        if (index >= 0) {
            int size = treePageSize();
            this.treePage = index / size;
        }
        this.selectedNodeKey = nodeKey;
        this.selectedTopicKey = null;
        this.detailPage = 0;
    }

    private void expandAncestors(TreeItem item) {
        TreeItem current = item;
        while (current != null) {
            if (current.expandable()) {
                this.expanded.add(current.key);
                this.forcedCollapsed.remove(current.key);
            }
            current = this.parentMap.get(current);
        }
    }

    private int canonicalRowIndex(String nodeKey) {
        for (int i = 0; i < this.treeRows.size(); i++) {
            Row row = this.treeRows.get(i);
            if (row.item != null && row.item.kind == TreeItem.Kind.NODE
                && !row.item.reference && nodeKey.equals(row.item.nodeKey)) {
                return i;
            }
        }
        return -1;
    }

    public void selectTopic(String topicKey) {
        DependencyGraph.Topic topic = findTopic(topicKey);
        if (topic == null) {
            return;
        }
        this.selectedTopicKey = topicKey;
        this.selectedNodeKey = null;
        this.detailPage = 0;
        if (ScreenUtil.currentScreen() == this) {
            this.rebuild();
        }
    }

    private boolean matchesNodeQuery(DependencyGraph.Node node, String q) {
        if (node == null) {
            return false;
        }
        if (q == null || q.isEmpty()) {
            return true;
        }
        return contains(node.name, q) || contains(node.modId, q) || contains(node.version, q)
            || contains(node.statusText, q) || contains(node.note, q)
            || contains(node.file, q) || contains(node.side, q);
    }

    private boolean matchesTopicQuery(DependencyGraph.Topic topic, String q) {
        if (topic == null) {
            return false;
        }
        if (q == null || q.isEmpty()) {
            return true;
        }
        return contains(topic.title, q) || contains(topic.note, q)
            || contains(topic.pill, q) || contains(topic.key, q);
    }

    private static boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private boolean nodeSelfVisible(TreeItem item, boolean includeRootInRequired) {
        if (item == null || item.node == null) {
            return false;
        }
        if (!this.query.isEmpty() && !matchesNodeQuery(item.node, this.query)) {
            return false;
        }
        if (this.filter == Filter.ALL) {
            return true;
        }
        String relation = item.relation;
        if (this.filter == Filter.REQUIRED) {
            return REL_REQUIRED.equals(relation) || REL_DEP_REQUIRED.equals(relation)
                || (includeRootInRequired && REL_ROOT.equals(relation));
        }
        if (this.filter == Filter.OPTIONAL) {
            return REL_OPTIONAL.equals(relation) || REL_DEP_OPTIONAL.equals(relation);
        }
        return item.node.hasProblem() || item.node.inCycle || item.cycle
            || (item.edge != null && item.edge.isProblem());
    }

    private boolean topicSelfVisible(TreeItem item) {
        if (item == null || item.topic == null) {
            return false;
        }
        if (!this.query.isEmpty() && !matchesTopicQuery(item.topic, this.query)) {
            return false;
        }
        if (this.filter == Filter.ALL) {
            return true;
        }
        if (this.filter == Filter.PROBLEMS) {
            return item.topic.isProblem();
        }
        return false;
    }

    private boolean treeSelfVisible(TreeItem item) {
        if (item == null) {
            return false;
        }
        if (item.kind == TreeItem.Kind.GROUP) {
            return false;
        }
        if (item.kind == TreeItem.Kind.TOPIC) {
            return topicSelfVisible(item);
        }
        return nodeSelfVisible(item, true);
    }

    private boolean subtreeVisible(TreeItem item, IdentityHashMap<TreeItem, Boolean> cache) {
        Boolean known = cache.get(item);
        if (known != null) {
            return known.booleanValue();
        }
        boolean visible = treeSelfVisible(item);
        for (TreeItem child : item.children) {
            if (subtreeVisible(child, cache)) {
                visible = true;
            }
        }
        cache.put(item, Boolean.valueOf(visible));
        return visible;
    }

    private boolean displayExpanded(TreeItem item, boolean activeSearchOrFilter) {
        if (activeSearchOrFilter) {
            return !this.forcedCollapsed.contains(item.key);
        }
        return this.expanded.contains(item.key);
    }

    private void ensureTreeRows() {
        ensureModel();
        if (!this.treeRowsDirty) {
            return;
        }
        this.treeRowsDirty = false;
        this.treeRows.clear();
        boolean active = !this.query.isEmpty() || this.filter != Filter.ALL;
        IdentityHashMap<TreeItem, Boolean> cache = new IdentityHashMap<>();
        List<TreeItem> visibleRoots = new ArrayList<>();
        for (TreeItem root : this.modelRoots) {
            if (subtreeVisible(root, cache)) {
                visibleRoots.add(root);
            }
        }
        for (int i = 0; i < visibleRoots.size(); i++) {
            boolean last = i == visibleRoots.size() - 1;
            collectTreeRows(visibleRoots.get(i), 0, Collections.<Boolean>emptyList(), last,
                active, cache, this.treeRows);
        }
    }

    private void collectTreeRows(TreeItem item, int depth, List<Boolean> guides, boolean last,
                                 boolean active, IdentityHashMap<TreeItem, Boolean> cache,
                                 List<Row> out) {
        out.add(new Row(item, null, depth, guides, last));
        if (!item.expandable() || !displayExpanded(item, active)) {
            return;
        }
        List<TreeItem> visibleChildren = new ArrayList<>();
        for (TreeItem child : item.children) {
            if (subtreeVisible(child, cache)) {
                visibleChildren.add(child);
            }
        }
        List<Boolean> childGuides;
        if (depth == 0) {
            childGuides = Collections.emptyList();
        } else {
            childGuides = new ArrayList<>(guides);
            childGuides.add(Boolean.valueOf(!last));
        }
        for (int i = 0; i < visibleChildren.size(); i++) {
            boolean childLast = i == visibleChildren.size() - 1;
            collectTreeRows(visibleChildren.get(i), depth + 1, childGuides, childLast,
                active, cache, out);
        }
    }

    private boolean listFilterMatches(TreeItem item) {
        if (item == null || item.node == null) {
            return false;
        }
        if (this.filter == Filter.ALL) {
            return true;
        }
        String relation = item.relation;
        if (this.filter == Filter.REQUIRED) {
            return REL_REQUIRED.equals(relation) || REL_DEP_REQUIRED.equals(relation);
        }
        if (this.filter == Filter.OPTIONAL) {
            return REL_OPTIONAL.equals(relation) || REL_DEP_OPTIONAL.equals(relation);
        }
        return item.node.hasProblem() || item.node.inCycle || item.cycle
            || (item.edge != null && item.edge.isProblem());
    }

    private void ensureListRows() {
        ensureModel();
        if (!this.listRowsDirty) {
            return;
        }
        this.listRowsDirty = false;
        this.listRows.clear();
        List<TreeItem> roots = new ArrayList<>();
        List<TreeItem> required = new ArrayList<>();
        List<TreeItem> optional = new ArrayList<>();
        List<TreeItem> conflicts = new ArrayList<>();
        for (TreeItem item : this.canonicalItems) {
            if (item.node == null) {
                continue;
            }
            if (item.isRoot || REL_ROOT.equals(item.relation)) {
                roots.add(item);
            } else if (REL_REQUIRED.equals(item.relation) || REL_DEP_REQUIRED.equals(item.relation)) {
                required.add(item);
            } else if (REL_OPTIONAL.equals(item.relation) || REL_DEP_OPTIONAL.equals(item.relation)) {
                optional.add(item);
            } else if (REL_CONFLICT.equals(item.relation)) {
                conflicts.add(item);
            }
        }
        Comparator<TreeItem> byName = new Comparator<TreeItem>() {
            @Override
            public int compare(TreeItem first, TreeItem second) {
                int byTitle = DependencyGraph.displayName(first.node)
                    .compareToIgnoreCase(DependencyGraph.displayName(second.node));
                if (byTitle != 0) {
                    return byTitle;
                }
                return text(first.node.modId).compareToIgnoreCase(text(second.node.modId));
            }
        };
        Collections.sort(required, byName);
        Collections.sort(optional, byName);
        Collections.sort(conflicts, byName);
        addListSection(this.rootKey == null ? "Корни леса" : "Корень", roots);
        addListSection("Обязательные зависимости", required);
        addListSection("Опциональные связи", optional);
        addListSection("Конфликты", conflicts);
    }

    private void addListSection(String title, List<TreeItem> items) {
        List<TreeItem> visible = new ArrayList<>();
        for (TreeItem item : items) {
            if (!this.query.isEmpty() && !matchesNodeQuery(item.node, this.query)) {
                continue;
            }
            if (!listFilterMatches(item)) {
                continue;
            }
            visible.add(item);
        }
        if (visible.isEmpty()) {
            return;
        }
        this.listRows.add(new Row(null, title + " (" + visible.size() + ")",
            0, Collections.<Boolean>emptyList(), true));
        for (TreeItem item : visible) {
            this.listRows.add(new Row(item, null, 0, Collections.<Boolean>emptyList(), true));
        }
    }

    private int treePageSize() {
        return Math.max(1, (listBottom() - ROWS_TOP) / ROW_H);
    }

    private int treePageCount() {
        return Math.max(1, (this.treeRows.size() + treePageSize() - 1) / treePageSize());
    }

    private int listPageCount() {
        int size = treePageSize();
        return Math.max(1, (this.listRows.size() + size - 1) / size);
    }

    private boolean isDependentRelation(String relation) {
        return REL_DEP_REQUIRED.equals(relation) || REL_DEP_OPTIONAL.equals(relation);
    }

    private SchemaLayout ensureSchemaLayout() {
        ensureModel();
        int currentWidth = contentWidth();
        if (!this.schemaDirty && this.schemaLayout != null
            && this.schemaLayout.contentWidth == currentWidth) {
            return this.schemaLayout;
        }
        this.schemaDirty = false;
        SchemaLayout layout = new SchemaLayout();
        layout.contentWidth = currentWidth;
        boolean active = !this.query.isEmpty() || this.filter != Filter.ALL;
        Set<String> visibleKeys = new LinkedHashSet<>();
        if (!active) {
            for (TreeItem item : this.canonicalItems) {
                if (item.node != null && !isDependentRelation(item.relation)) {
                    visibleKeys.add(item.nodeKey);
                }
            }
        } else {
            Set<String> matching = new LinkedHashSet<>();
            for (TreeItem item : this.canonicalItems) {
                if (item.node == null || isDependentRelation(item.relation)) {
                    continue;
                }
                if (nodeSelfVisible(item, false)) {
                    matching.add(item.nodeKey);
                }
            }
            for (String key : matching) {
                String current = key;
                while (current != null && visibleKeys.add(current)) {
                    TreeItem item = this.canonicalByNodeKey.get(current);
                    current = item == null ? null : item.parentNodeKey;
                }
            }
        }
        Map<Integer, List<TreeItem>> byLevel = new LinkedHashMap<>();
        for (String key : visibleKeys) {
            TreeItem item = this.canonicalByNodeKey.get(key);
            if (item == null || item.node == null) {
                continue;
            }
            List<TreeItem> column = byLevel.get(Integer.valueOf(item.level));
            if (column == null) {
                column = new ArrayList<>();
                byLevel.put(Integer.valueOf(item.level), column);
            }
            column.add(item);
        }
        List<Integer> levels = new ArrayList<>(byLevel.keySet());
        Collections.sort(levels);
        int maxRows = 0;
        for (Integer level : levels) {
            layout.levels.add(level);
            List<TreeItem> column = byLevel.get(level);
            Collections.sort(column, new Comparator<TreeItem>() {
                @Override
                public int compare(TreeItem first, TreeItem second) {
                    int byTitle = DependencyGraph.displayName(first.node)
                        .compareToIgnoreCase(DependencyGraph.displayName(second.node));
                    if (byTitle != 0) {
                        return byTitle;
                    }
                    return text(first.node.modId).compareToIgnoreCase(text(second.node.modId));
                }
            });
            for (int row = 0; row < column.size(); row++) {
                TreeItem item = column.get(row);
                layout.nodes.put(item.nodeKey, new SchemaNode(item.node, level.intValue(), row));
            }
            if (column.size() > maxRows) {
                maxRows = column.size();
            }
        }
        int contentW = contentWidth();
        int boxW = schemaBoxWidth(contentW);
        int gapX = 14;
        layout.columnsPerPage = Math.max(1, (contentW + gapX) / (boxW + gapX));
        layout.rowsPerPage = Math.max(1, (listBottom() - ROWS_TOP) / (26 + 6));
        layout.columnPages = Math.max(1,
            (layout.levels.size() + layout.columnsPerPage - 1) / layout.columnsPerPage);
        layout.rowPages = Math.max(1,
            (maxRows + layout.rowsPerPage - 1) / layout.rowsPerPage);
        layout.visibleColumns = layout.columnsPerPage;
        layout.visibleRows = layout.rowsPerPage;
        this.schemaLayout = layout;
        return layout;
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        syncQuery();
        ensureModel();
        ensureActiveRows();
        clampPages();
        updateNavButtons();
        this.hits.clear();
        drawHeader(graphics);
        drawSearchRow(graphics, mouseX, mouseY);
        drawViewBar(graphics, mouseX, mouseY);
        drawFilterChips(graphics, mouseX, mouseY);
        if (this.view == View.TREE) {
            drawTreeView(graphics, mouseX, mouseY);
        } else if (this.view == View.SCHEMA) {
            drawSchemaView(graphics, mouseX, mouseY);
        } else {
            drawListView(graphics, mouseX, mouseY);
        }
        if (wideLayout()) {
            drawDetailPanel(graphics, mouseX, mouseY);
        }
        drawBottomInfo(graphics);
    }

    private void drawHeader(UiGraphics graphics) {
        graphics.centeredText(this.font, UiText.fit(this.font, "Дерево зависимостей",
            Math.max(40, this.width - 16)), this.width / 2, 6, 0xFFFFFFFF);
        String left = "Модов: " + this.graph.installedNodes().size()
            + " • узлов: " + this.graph.nodes().size()
            + " • связей: " + this.graph.edges().size();
        String right = " • проблем: " + this.graph.problemCount();
        int y = 17;
        int maxWidth = Math.max(40, this.width - 16);
        if (this.font.width(left + right) <= maxWidth) {
            int total = this.font.width(left) + this.font.width(right);
            int x = this.width / 2 - total / 2;
            graphics.text(this.font, left, x, y, DependencyDetails.COLOR_TEXT, false);
            graphics.text(this.font, right, x + this.font.width(left), y,
                this.graph.problemCount() > 0 ? DependencyDetails.COLOR_ERROR
                    : DependencyDetails.COLOR_OK, false);
        } else {
            graphics.centeredText(this.font, UiText.fit(this.font, left + right, maxWidth),
                this.width / 2, y, DependencyDetails.COLOR_TEXT);
        }
    }

    private void drawSearchRow(UiGraphics graphics, int mouseX, int mouseY) {
        int rootW = rootButtonWidth();
        int rootX = this.width - SIDE_MARGIN - rootW;
        int rootY = SEARCH_Y;
        boolean hover = inside(mouseX, mouseY, rootX, rootY, rootW, 18);
        graphics.fill(rootX, rootY, rootX + rootW, rootY + 18,
            hover ? 0xFF384250 : 0xFF242A33);
        drawBorder(graphics, rootX, rootY, rootX + rootW, rootY + 18, 0xFF556070);
        String rootName = this.rootKey == null ? "Лес"
            : DependencyGraph.displayName(this.graph.node(this.rootKey));
        String label = UiText.fit(this.font, "Корень: " + rootName, rootW - 8);
        graphics.text(this.font, label, rootX + 4, rootY + 5, 0xFFDDDDDD, false);
        this.hits.add(new Hit(rootX, rootY, rootX + rootW, rootY + 18, "root", null));
    }

    private void drawViewBar(UiGraphics graphics, int mouseX, int mouseY) {
        int y = VIEW_Y;
        int height = 18;
        String expandLabel = "Развернуть";
        String collapseLabel = "Свернуть";
        int toolsW = this.font.width(expandLabel) + 10 + this.font.width(collapseLabel) + 10 + 4;
        boolean showTools = this.view == View.TREE && this.width >= 320;
        int areaW = this.width - SIDE_MARGIN * 2 - (showTools ? toolsW + 8 : 0);
        int gap = 3;
        View[] views = View.values();
        int btnW = Math.max(36, (areaW - gap * (views.length - 1)) / views.length);
        int x = SIDE_MARGIN;
        for (View option : views) {
            boolean selected = option == this.view;
            boolean hover = inside(mouseX, mouseY, x, y, btnW, height);
            graphics.fill(x, y, x + btnW, y + height,
                selected ? 0xFF2F4F6F : (hover ? 0xFF343C48 : 0xFF242A33));
            drawBorder(graphics, x, y, x + btnW, y + height,
                selected ? DependencyDetails.COLOR_ACCENT : 0xFF444B55);
            String label = UiText.fit(this.font, option.label, btnW - 6);
            graphics.text(this.font, label, x + (btnW - this.font.width(label)) / 2,
                y + 5, selected ? 0xFFFFFFFF : 0xFFCCCCCC, false);
            this.hits.add(new Hit(x, y, x + btnW, y + height, "view", option.name()));
            x += btnW + gap;
        }
        if (showTools) {
            int tx = this.width - SIDE_MARGIN - toolsW;
            tx = drawToolButton(graphics, mouseX, mouseY, tx, y, expandLabel, "expandAll");
            drawToolButton(graphics, mouseX, mouseY, tx, y, collapseLabel, "collapseAll");
        }
    }

    private int drawToolButton(UiGraphics graphics, int mouseX, int mouseY, int x, int y,
                               String label, String action) {
        int w = this.font.width(label) + 10;
        boolean hover = inside(mouseX, mouseY, x, y, w, 18);
        graphics.fill(x, y, x + w, y + 18, hover ? 0xFF343C48 : 0xFF242A33);
        drawBorder(graphics, x, y, x + w, y + 18, 0xFF444B55);
        graphics.text(this.font, label, x + 5, y + 5, 0xFFCCCCCC, false);
        this.hits.add(new Hit(x, y, x + w, y + 18, action, null));
        return x + w + 4;
    }

    private int filterCount(Filter option) {
        if (option == Filter.REQUIRED) {
            return this.requiredCount;
        }
        if (option == Filter.OPTIONAL) {
            return this.optionalCount;
        }
        if (option == Filter.PROBLEMS) {
            return this.problemCount;
        }
        return this.allCount;
    }

    private void drawFilterChips(UiGraphics graphics, int mouseX, int mouseY) {
        int gap = 4;
        int totalW = Math.max(80, this.width - SIDE_MARGIN * 2);
        Filter[] filters = Filter.values();
        int chipW = Math.max(30, (totalW - gap * (filters.length - 1)) / filters.length);
        int y = FILTER_Y;
        int height = 16;
        int x = SIDE_MARGIN;
        for (Filter option : filters) {
            boolean selected = option == this.filter;
            boolean hover = inside(mouseX, mouseY, x, y, chipW, height);
            int count = filterCount(option);
            graphics.fill(x, y, x + chipW, y + height,
                selected ? 0xFF2F4F6F : (hover ? 0xFF343C48 : 0xFF22262D));
            drawBorder(graphics, x, y, x + chipW, y + height,
                selected ? DependencyDetails.COLOR_ACCENT : 0xFF3C424C);
            String label = UiText.fit(this.font, option.label + " " + count, chipW - 6);
            int color = selected ? 0xFFFFFFFF
                : (option == Filter.PROBLEMS && count > 0 ? DependencyDetails.COLOR_WARN
                    : 0xFFCCCCCC);
            graphics.text(this.font, label, x + (chipW - this.font.width(label)) / 2,
                y + 4, color, false);
            this.hits.add(new Hit(x, y, x + chipW, y + height, "filter", option.name()));
            x += chipW + gap;
        }
    }

    private void drawTreeView(UiGraphics graphics, int mouseX, int mouseY) {
        int contentX = SIDE_MARGIN;
        int contentW = contentWidth();
        boolean columns = schemaColumnsMode(contentW);
        int typeW = 76;
        int verW = 52;
        int statusW = 82;
        int mainW = columns ? contentW - typeW - verW - statusW : contentW;
        int typeX = contentX + mainW + 2;
        int verX = typeX + typeW;
        int statusX = verX + verW;
        if (columns) {
            graphics.text(this.font, "Связь", contentX + 4, HEADER_Y, 0xFF888888, false);
            graphics.text(this.font, "Тип", typeX, HEADER_Y, 0xFF888888, false);
            graphics.text(this.font, "Версия", verX, HEADER_Y, 0xFF888888, false);
            graphics.text(this.font, "Состояние", statusX, HEADER_Y, 0xFF888888, false);
        }
        if (this.treeRows.isEmpty()) {
            drawEmpty(graphics, "Ничего не найдено. Измените запрос или фильтр.");
            return;
        }
        int size = treePageSize();
        int from = this.treePage * size;
        int to = Math.min(this.treeRows.size(), from + size);
        int y = ROWS_TOP;
        boolean active = !this.query.isEmpty() || this.filter != Filter.ALL;
        for (int i = from; i < to; i++) {
            Row row = this.treeRows.get(i);
            boolean hovered = mouseY >= y && mouseY < y + ROW_H
                && mouseX >= contentX && mouseX < contentX + contentW;
            drawTreeRow(graphics, row, contentX, y, contentW, columns, mainW, typeX, verX,
                statusX, hovered, active);
            y += ROW_H;
        }
    }

    private void drawTreeRow(UiGraphics graphics, Row row, int contentX, int y, int contentW,
                             boolean columns, int mainW, int typeX, int verX, int statusX,
                             boolean hovered, boolean active) {
        TreeItem item = row.item;
        if (item == null) {
            return;
        }
        boolean selected = (item.kind == TreeItem.Kind.NODE && !item.reference
                && item.nodeKey != null && item.nodeKey.equals(this.selectedNodeKey))
            || (item.kind == TreeItem.Kind.TOPIC && item.topicKey != null
                && item.topicKey.equals(this.selectedTopicKey));
        if (selected) {
            graphics.fill(contentX, y, contentX + contentW, y + ROW_H, 0x44335588);
        } else if (hovered) {
            graphics.fill(contentX, y, contentX + contentW, y + ROW_H, 0x22FFFFFF);
        }
        int guideColor = 0xFF3A4650;
        int centerY = y + ROW_H / 2;
        for (int i = 0; i < row.guides.size(); i++) {
            if (row.guides.get(i).booleanValue()) {
                int gx = contentX + 4 + i * 11 + 3;
                graphics.fill(gx, y, gx + 1, y + ROW_H, guideColor);
            }
        }
        int chevX = contentX + 4 + row.depth * 11;
        if (row.depth > 0) {
            int gx = contentX + 4 + (row.depth - 1) * 11 + 3;
            graphics.fill(gx, centerY, gx + 6, centerY + 1, guideColor);
            if (row.last) {
                graphics.fill(gx, y, gx + 1, centerY, guideColor);
            } else {
                graphics.fill(gx, y, gx + 1, y + ROW_H, guideColor);
            }
        }
        boolean expanded = displayExpanded(item, active);
        if (item.expandable()) {
            graphics.text(this.font, expanded ? "▾" : "▸", chevX, y + 6, 0xFFCCCCCC, false);
        }
        int iconX = chevX + 9;
        int statusColor = itemColor(item);
        graphics.fill(iconX, y + 8, iconX + 5, y + 13, statusColor);
        int labelX = chevX + 16;
        int labelW = Math.max(24, contentX + mainW - labelX - 4);
        String line1;
        String line2;
        int line1Color;
        if (item.kind == TreeItem.Kind.GROUP) {
            line1 = item.title + " (" + item.children.size() + ")";
            line2 = item.hint == null ? "" : item.hint;
            line1Color = DependencyDetails.COLOR_HEADING;
        } else if (item.kind == TreeItem.Kind.TOPIC) {
            line1 = item.title;
            line2 = item.topic == null ? "" : item.topic.note;
            line1Color = DependencyDetails.severityColor(item.topic);
        } else {
            String name = DependencyGraph.displayName(item.node);
            if (item.reference) {
                name += item.cycle ? "  [цикл]" : "  [общая]";
            }
            line1 = name;
            line2 = nodeSubtitle(item, columns);
            line1Color = item.reference ? 0xFFAAAAAA
                : (item.isRoot ? 0xFFFFFFFF : 0xFFE6E6E6);
        }
        if (columns) {
            graphics.text(this.font, UiText.fit(this.font, line1, labelW), labelX,
                y + 2, line1Color, false);
            graphics.text(this.font, UiText.fit(this.font, line2, labelW), labelX,
                y + 11, 0xFF999999, false);
            String typeLabel = typeLabel(item);
            graphics.text(this.font, UiText.fit(this.font, typeLabel, 72),
                typeX, y + 6, 0xFFB0B8C4, false);
            String version = versionLabel(item);
            graphics.text(this.font, UiText.fit(this.font, version, 48),
                verX, y + 6, 0xFF9AA4B2, false);
            drawStatusCell(graphics, item, statusX, y + 6, 78);
        } else {
            String statusText = statusLabel(item);
            int statusColor2 = statusColor(item);
            int statusW = Math.min(88, this.font.width(statusText) + 4);
            int statusTextX = contentX + contentW - statusW;
            graphics.text(this.font, UiText.fit(this.font, statusText, statusW),
                statusTextX, y + 6, statusColor2, false);
            int lineW = Math.max(20, labelW - statusW - 4);
            graphics.text(this.font, UiText.fit(this.font, line1, lineW), labelX,
                y + 2, line1Color, false);
            graphics.text(this.font, UiText.fit(this.font, line2, lineW), labelX,
                y + 11, 0xFF999999, false);
        }
        int rowStart = contentX;
        String kind;
        String value;
        if (item.kind == TreeItem.Kind.GROUP) {
            kind = "toggle";
            value = item.key;
        } else if (item.kind == TreeItem.Kind.TOPIC) {
            kind = "topic";
            value = item.topicKey;
        } else if (item.reference) {
            kind = "ref";
            value = item.nodeKey;
        } else {
            kind = "node";
            value = item.nodeKey;
        }
        this.hits.add(new Hit(rowStart, y, contentX + contentW, y + ROW_H, kind, value));
        if (item.expandable()) {
            this.hits.add(new Hit(chevX - 2, y, chevX + 12, y + ROW_H, "toggle", item.key));
        }
    }

    private String nodeSubtitle(TreeItem item, boolean columns) {
        if (item.reference) {
            return item.cycle ? "цикл • нажмите, чтобы перейти"
                : "общая зависимость • нажмите, чтобы перейти";
        }
        if (item.node != null && item.node.missing) {
            return "modId: " + text(item.node.modId) + " • отсутствует в mods";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(text(item.node.modId));
        if (notEmpty(item.node.version)) {
            builder.append(" • ").append(item.node.version.trim());
        }
        if (!columns) {
            builder.append(" • ").append(relationLabel(item.relation));
        }
        if (item.node.shared) {
            builder.append(" • общая");
        }
        return builder.toString();
    }

    private String typeLabel(TreeItem item) {
        if (item.kind == TreeItem.Kind.GROUP) {
            return "группа";
        }
        if (item.kind == TreeItem.Kind.TOPIC) {
            return "тема";
        }
        if (item.reference) {
            return "ссылка";
        }
        if (REL_ROOT.equals(item.relation)) {
            return "корень";
        }
        if (REL_REQUIRED.equals(item.relation)) {
            return "обязат.";
        }
        if (REL_OPTIONAL.equals(item.relation)) {
            return "опцион.";
        }
        if (REL_CONFLICT.equals(item.relation)) {
            return "конфликт";
        }
        if (REL_DEP_REQUIRED.equals(item.relation)) {
            return "зависит";
        }
        if (REL_DEP_OPTIONAL.equals(item.relation)) {
            return "зависит (опц.)";
        }
        return "связь";
    }

    private String versionLabel(TreeItem item) {
        if (item.kind == TreeItem.Kind.NODE && item.node != null
            && notEmpty(item.node.version)) {
            return item.node.version;
        }
        return "-";
    }

    private String statusLabel(TreeItem item) {
        if (item.kind == TreeItem.Kind.GROUP) {
            return "подтема";
        }
        if (item.kind == TreeItem.Kind.TOPIC) {
            return item.topic == null ? "" : item.topic.pill;
        }
        if (item.node == null) {
            return "";
        }
        return item.node.statusText;
    }

    private int statusColor(TreeItem item) {
        if (item.kind == TreeItem.Kind.GROUP) {
            return 0xFF888888;
        }
        if (item.kind == TreeItem.Kind.TOPIC) {
            return DependencyDetails.severityColor(item.topic);
        }
        return item.node == null ? DependencyDetails.COLOR_MUTED
            : DependencyDetails.statusColor(item.node.status);
    }

    private int itemColor(TreeItem item) {
        if (item.kind == TreeItem.Kind.GROUP) {
            return DependencyDetails.COLOR_ACCENT;
        }
        if (item.kind == TreeItem.Kind.TOPIC) {
            return DependencyDetails.severityColor(item.topic);
        }
        return item.node == null ? DependencyDetails.COLOR_MUTED
            : DependencyDetails.statusColor(item.node.status);
    }

    private void drawStatusCell(UiGraphics graphics, TreeItem item, int x, int y, int maxW) {
        graphics.text(this.font, UiText.fit(this.font, statusLabel(item), maxW), x, y,
            statusColor(item), false);
    }

    private static String relationLabel(String relation) {
        if (REL_ROOT.equals(relation)) {
            return "корень";
        }
        if (REL_REQUIRED.equals(relation)) {
            return "обязательная";
        }
        if (REL_OPTIONAL.equals(relation)) {
            return "опциональная";
        }
        if (REL_CONFLICT.equals(relation)) {
            return "конфликт";
        }
        if (REL_DEP_REQUIRED.equals(relation)) {
            return "зависит";
        }
        if (REL_DEP_OPTIONAL.equals(relation)) {
            return "зависит (опц.)";
        }
        return "связь";
    }

    private void drawEmpty(UiGraphics graphics, String message) {
        int centerX = SIDE_MARGIN + contentWidth() / 2;
        int y = ROWS_TOP + 20;
        for (String line : UiText.wrap(this.font, message, Math.max(80, contentWidth() - 24))) {
            graphics.centeredText(this.font, line, centerX, y, DependencyDetails.COLOR_MUTED);
            y += 11;
        }
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void drawBorder(UiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        graphics.fill(x1, y1, x2, y1 + 1, color);
        graphics.fill(x1, y2 - 1, x2, y2, color);
        graphics.fill(x1, y1, x1 + 1, y2, color);
        graphics.fill(x2 - 1, y1, x2, y2, color);
    }

    private static boolean notEmpty(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value.trim();
    }

    private void drawListView(UiGraphics graphics, int mouseX, int mouseY) {
        int contentX = SIDE_MARGIN;
        int contentW = contentWidth();
        boolean columns = contentW >= 500;
        int typeW = 76;
        int verW = 52;
        int statusW = 82;
        int mainW = columns ? contentW - typeW - verW - statusW : contentW;
        int typeX = contentX + mainW + 2;
        int verX = typeX + typeW;
        int statusX = verX + verW;
        if (columns) {
            graphics.text(this.font, "Связь", contentX + 4, HEADER_Y, 0xFF888888, false);
            graphics.text(this.font, "Тип", typeX, HEADER_Y, 0xFF888888, false);
            graphics.text(this.font, "Версия", verX, HEADER_Y, 0xFF888888, false);
            graphics.text(this.font, "Состояние", statusX, HEADER_Y, 0xFF888888, false);
        }
        if (this.listRows.isEmpty()) {
            drawEmpty(graphics, "Ничего не найдено. Измените запрос или фильтр.");
            return;
        }
        int size = treePageSize();
        int from = this.listPage * size;
        int to = Math.min(this.listRows.size(), from + size);
        int y = ROWS_TOP;
        for (int i = from; i < to; i++) {
            Row row = this.listRows.get(i);
            if (row.item == null) {
                graphics.fill(contentX, y, contentX + contentW, y + ROW_H, 0x332F4F6F);
                graphics.fill(contentX, y + ROW_H - 1, contentX + contentW, y + ROW_H,
                    0xFF3C4654);
                graphics.text(this.font,
                    UiText.fit(this.font, row.section, contentW - 8), contentX + 4,
                    y + 6, DependencyDetails.COLOR_HEADING, false);
            } else {
                drawListNodeRow(graphics, row.item, contentX, y, contentW, columns, mainW,
                    typeX, verX, statusX, mouseX, mouseY);
            }
            y += ROW_H;
        }
    }

    private void drawListNodeRow(UiGraphics graphics, TreeItem item, int contentX, int y,
                                 int contentW, boolean columns, int mainW, int typeX,
                                 int verX, int statusX, int mouseX, int mouseY) {
        boolean hovered = mouseY >= y && mouseY < y + ROW_H
            && mouseX >= contentX && mouseX < contentX + contentW;
        boolean selected = this.selectedTopicKey == null && item.nodeKey != null
            && item.nodeKey.equals(this.selectedNodeKey);
        if (selected) {
            graphics.fill(contentX, y, contentX + contentW, y + ROW_H, 0x44335588);
        } else if (hovered) {
            graphics.fill(contentX, y, contentX + contentW, y + ROW_H, 0x22FFFFFF);
        }
        graphics.fill(contentX + 4, y + 8, contentX + 9, y + 13, itemColor(item));
        int labelX = contentX + 14;
        int labelW = Math.max(24, contentX + mainW - labelX - 4);
        String line1 = DependencyGraph.displayName(item.node);
        String line2 = nodeSubtitle(item, columns);
        if (columns) {
            graphics.text(this.font, UiText.fit(this.font, line1, labelW), labelX, y + 2,
                0xFFFFFFFF, false);
            graphics.text(this.font, UiText.fit(this.font, line2, labelW), labelX, y + 11,
                0xFF999999, false);
            graphics.text(this.font, UiText.fit(this.font, typeLabel(item), 72), typeX,
                y + 6, 0xFFB0B8C4, false);
            graphics.text(this.font, UiText.fit(this.font, versionLabel(item), 48), verX,
                y + 6, 0xFF9AA4B2, false);
            drawStatusCell(graphics, item, statusX, y + 6, 78);
        } else {
            String statusText = statusLabel(item);
            int statusColor = statusColor(item);
            int statusW = Math.min(88, this.font.width(statusText) + 4);
            int statusTextX = contentX + contentW - statusW;
            graphics.text(this.font, UiText.fit(this.font, statusText, statusW),
                statusTextX, y + 6, statusColor, false);
            int lineW = Math.max(20, labelW - statusW - 4);
            graphics.text(this.font, UiText.fit(this.font, line1, lineW), labelX, y + 2,
                0xFFFFFFFF, false);
            graphics.text(this.font, UiText.fit(this.font, line2, lineW), labelX, y + 11,
                0xFF999999, false);
        }
        this.hits.add(new Hit(contentX, y, contentX + contentW, y + ROW_H, "node",
            item.nodeKey));
    }

    private void drawSchemaView(UiGraphics graphics, int mouseX, int mouseY) {
        SchemaLayout layout = ensureSchemaLayout();
        int contentX = SIDE_MARGIN;
        int contentW = contentWidth();
        int boxW = schemaBoxWidth(contentW);
        int gapX = 14;
        int boxH = 26;
        int gapY = 6;
        int titleY = 103;
        drawSchemaToolbar(graphics, mouseX, mouseY, layout, contentX);
        if (layout.levels.isEmpty()) {
            drawEmpty(graphics, "Нет узлов для схемы. Измените запрос или фильтр.");
            return;
        }
        int colStart = this.schemaColumnPage * layout.columnsPerPage;
        int colEnd = Math.min(layout.levels.size(), colStart + layout.columnsPerPage);
        int rowStart = this.schemaRowPage * layout.rowsPerPage;
        int rowEnd = rowStart + layout.rowsPerPage;
        for (int c = colStart; c < colEnd; c++) {
            int level = layout.levels.get(c).intValue();
            int colX = contentX + (c - colStart) * (boxW + gapX);
            String title = level == 0 ? "Корни" : "Уровень " + level;
            graphics.text(this.font, UiText.fit(this.font, title, boxW), colX + 2,
                titleY, 0xFF9AA4B2, false);
        }
        Map<String, int[]> boxes = new LinkedHashMap<>();
        List<SchemaNode> visibleNodes = new ArrayList<>();
        for (SchemaNode sn : layout.nodes.values()) {
            int colPos = layout.levels.indexOf(Integer.valueOf(sn.level));
            if (colPos < colStart || colPos >= colEnd) {
                continue;
            }
            if (sn.row < rowStart || sn.row >= rowEnd) {
                continue;
            }
            int bx = contentX + (colPos - colStart) * (boxW + gapX);
            int by = ROWS_TOP + (sn.row - rowStart) * (boxH + gapY);
            boxes.put(sn.node.key, new int[]{bx, by});
            visibleNodes.add(sn);
        }
        int seq = 0;
        for (DependencyGraph.Edge edge : this.graph.edges()) {
            if (edge.from == null || edge.to == null) {
                continue;
            }
            int[] source = boxes.get(edge.from.key);
            int[] target = boxes.get(edge.to.key);
            if (source == null || target == null) {
                continue;
            }
            int sourceCol = (source[0] - contentX) / (boxW + gapX);
            int targetCol = (target[0] - contentX) / (boxW + gapX);
            int sy = source[1] + boxH / 2;
            int ty = target[1] + boxH / 2;
            int color;
            boolean dashed;
            if (edge.type == DependencyGraph.EdgeType.CONFLICT || edge.cycle) {
                color = DependencyDetails.COLOR_ERROR;
                dashed = false;
            } else if (edge.to.missing) {
                color = DependencyDetails.COLOR_ERROR;
                dashed = edge.type == DependencyGraph.EdgeType.OPTIONAL;
            } else if (edge.type == DependencyGraph.EdgeType.OPTIONAL) {
                color = 0xFF8899AA;
                dashed = true;
            } else {
                color = 0xFF6688AA;
                dashed = false;
            }
            int spread = ((seq % 3) - 1) * 2;
            seq++;
            if (targetCol > sourceCol) {
                int channelX = source[0] + boxW + gapX / 2 + spread;
                channelX = Math.max(source[0] + boxW + 2,
                    Math.min(channelX, target[0] - 2));
                drawRoute(graphics, source[0] + boxW, sy, channelX, ty,
                    target[0], color, dashed);
            } else if (targetCol == sourceCol) {
                int channelX = Math.min(contentX + contentW - 1,
                    source[0] + boxW + gapX / 2 + spread);
                drawRoute(graphics, source[0] + boxW, sy, channelX, ty,
                    target[0] + boxW, color, dashed);
            } else {
                int channelX = Math.max(contentX, source[0] - gapX / 2 + spread);
                drawRoute(graphics, source[0], sy, channelX, ty,
                    target[0] + boxW, color, dashed);
            }
        }
        for (SchemaNode sn : visibleNodes) {
            int[] box = boxes.get(sn.node.key);
            int bx = box[0];
            int by = box[1];
            boolean selected = this.selectedTopicKey == null
                && sn.node.key.equals(this.selectedNodeKey);
            boolean hover = inside(mouseX, mouseY, bx, by, boxW, boxH);
            int bg = selected ? 0xFF263447 : (hover ? 0xFF232E3B : 0xFF1C222B);
            graphics.fill(bx, by, bx + boxW, by + boxH, bg);
            drawBorder(graphics, bx, by, bx + boxW, by + boxH,
                selected ? 0xFFFFCC66 : (hover ? 0xFF8899AA : 0xFF3E4753));
            graphics.fill(bx, by, bx + 3, by + boxH,
                DependencyDetails.statusColor(sn.node.status));
            String name = UiText.fit(this.font, DependencyGraph.displayName(sn.node),
                boxW - 10);
            graphics.text(this.font, name, bx + 6, by + 3, 0xFFFFFFFF, false);
            String second;
            int secondColor = DependencyDetails.statusColor(sn.node.status);
            if (sn.node.missing) {
                second = "отсутствует";
                secondColor = DependencyDetails.COLOR_ERROR;
            } else {
                String version = notEmpty(sn.node.version) ? sn.node.version.trim()
                    : (notEmpty(sn.node.modId) ? sn.node.modId.trim() : "-");
                second = version + " • " + sn.node.statusText;
            }
            graphics.text(this.font, UiText.fit(this.font, second, boxW - 10), bx + 6,
                by + 14, secondColor, false);
            this.hits.add(new Hit(bx, by, bx + boxW, by + boxH, "node", sn.node.key));
        }
    }

    private void drawSchemaToolbar(UiGraphics graphics, int mouseX, int mouseY,
                                   SchemaLayout layout, int contentX) {
        int y = 91;
        int x = drawSchemaNavGroup(graphics, mouseX, mouseY, contentX, y, "Колонки",
            this.schemaColumnPage, layout.columnPages, "schemaColPrev", "schemaColNext");
        drawSchemaNavGroup(graphics, mouseX, mouseY, x + 12, y, "Ряды",
            this.schemaRowPage, layout.rowPages, "schemaRowPrev", "schemaRowNext");
    }

    private int drawSchemaNavGroup(UiGraphics graphics, int mouseX, int mouseY, int x, int y,
                                   String label, int page, int pages, String prevAction,
                                   String nextAction) {
        graphics.text(this.font, label, x, y, 0xFFCCCCCC, false);
        x += this.font.width(label) + 4;
        boolean canPrev = page > 0;
        x = drawSchemaArrow(graphics, mouseX, mouseY, x, y, "◀", canPrev, prevAction);
        String pageText = (page + 1) + "/" + Math.max(1, pages);
        graphics.text(this.font, pageText, x, y, 0xFFAAAAAA, false);
        x += this.font.width(pageText) + 4;
        boolean canNext = page + 1 < pages;
        x = drawSchemaArrow(graphics, mouseX, mouseY, x, y, "▶", canNext, nextAction);
        return x;
    }

    private int drawSchemaArrow(UiGraphics graphics, int mouseX, int mouseY, int x, int y,
                                String glyph, boolean enabled, String action) {
        boolean hover = enabled && inside(mouseX, mouseY, x, y - 1, 14, 13);
        graphics.fill(x, y - 1, x + 14, y + 12,
            !enabled ? 0xFF1A1D22 : (hover ? 0xFF3A4250 : 0xFF242A33));
        drawBorder(graphics, x, y - 1, x + 14, y + 12,
            enabled ? 0xFF556070 : 0xFF333840);
        graphics.text(this.font, glyph, x + (14 - this.font.width(glyph)) / 2, y,
            enabled ? 0xFFDDDDDD : 0xFF555555, false);
        this.hits.add(new Hit(x, y - 1, x + 14, y + 12, action, null));
        return x + 16;
    }

    private static void drawRoute(UiGraphics graphics, int startX, int startY, int channelX,
                                  int endY, int endX, int color, boolean dashed) {
        drawLineH(graphics, startX, channelX, startY, color, dashed);
        drawLineV(graphics, channelX, startY, endY, color, dashed);
        drawLineH(graphics, channelX, endX, endY, color, dashed);
    }

    private static void drawLineH(UiGraphics graphics, int x1, int x2, int y, int color,
                                  boolean dashed) {
        int start = Math.min(x1, x2);
        int end = Math.max(x1, x2);
        if (start >= end) {
            return;
        }
        if (!dashed) {
            graphics.fill(start, y, end, y + 1, color);
            return;
        }
        for (int x = start; x < end; x += 4) {
            graphics.fill(x, y, Math.min(end, x + 2), y + 1, color);
        }
    }

    private static void drawLineV(UiGraphics graphics, int x, int y1, int y2, int color,
                                  boolean dashed) {
        int start = Math.min(y1, y2);
        int end = Math.max(y1, y2);
        if (start >= end) {
            return;
        }
        if (!dashed) {
            graphics.fill(x, start, x + 1, end, color);
            return;
        }
        for (int y = start; y < end; y += 4) {
            graphics.fill(x, y, x + 1, Math.min(end, y + 2), color);
        }
    }

    private void drawBottomInfo(UiGraphics graphics) {
        int centerX = SIDE_MARGIN + contentWidth() / 2;
        int maxWidth = Math.max(60, contentWidth() - 8);
        if (this.view == View.TREE) {
            int pages = treePageCount();
            if (pages > 1) {
                String info = "Страница " + (this.treePage + 1) + " из " + pages
                    + " • строк: " + this.treeRows.size();
                graphics.centeredText(this.font, UiText.fit(this.font, info, maxWidth),
                    centerX, infoY(), 0xFFAAAAAA);
            }
        } else if (this.view == View.LIST) {
            int pages = listPageCount();
            if (pages > 1) {
                String info = "Страница " + (this.listPage + 1) + " из " + pages
                    + " • строк: " + this.listRows.size();
                graphics.centeredText(this.font, UiText.fit(this.font, info, maxWidth),
                    centerX, infoY(), 0xFFAAAAAA);
            }
        } else {
            graphics.centeredText(this.font,
                UiText.fit(this.font, "Схема: уровни слева направо, без масштабирования",
                    maxWidth), centerX, infoY(), 0xFF777777);
        }
    }

    private List<DependencyDetails.Line> detailLines(int textWidth) {
        String key = this.selectedTopicKey != null ? "t:" + this.selectedTopicKey
            : (this.selectedNodeKey != null ? "n:" + this.selectedNodeKey : "");
        if (key.equals(this.detailCacheKey) && textWidth == this.detailCacheWidth) {
            return this.detailLines;
        }
        this.detailCacheKey = key;
        this.detailCacheWidth = textWidth;
        if (key.isEmpty()) {
            this.detailLines = Collections.emptyList();
            return this.detailLines;
        }
        if (this.selectedTopicKey != null) {
            DependencyGraph.Topic topic = findTopic(this.selectedTopicKey);
            this.detailLines = topic == null ? Collections.<DependencyDetails.Line>emptyList()
                : DependencyDetails.build(this.graph, null, topic, this.font, textWidth);
        } else {
            DependencyGraph.Node node = this.graph.node(this.selectedNodeKey);
            this.detailLines = node == null ? Collections.<DependencyDetails.Line>emptyList()
                : DependencyDetails.build(this.graph, node, null, this.font, textWidth);
        }
        return this.detailLines;
    }

    private void drawDetailPanel(UiGraphics graphics, int mouseX, int mouseY) {
        int px = panelX();
        int pw = panelWidth();
        int top = 92;
        int bottom = this.height - 42;
        if (bottom <= top + 30) {
            return;
        }
        graphics.fill(px, top, px + pw, bottom, 0xFF171B21);
        drawBorder(graphics, px, top, px + pw, bottom, 0xFF3A434F);
        int innerX = px + 6;
        int innerW = Math.max(40, pw - 12);
        DependencyGraph.Node node = this.selectedTopicKey == null && this.selectedNodeKey != null
            ? this.graph.node(this.selectedNodeKey) : null;
        DependencyGraph.Topic topic = this.selectedTopicKey != null
            ? findTopic(this.selectedTopicKey) : null;
        if (node == null && topic == null) {
            int y = top + 8;
            for (String line : UiText.wrap(this.font,
                "Выберите мод или тему слева, чтобы увидеть детали.", innerW)) {
                graphics.text(this.font, line, innerX, y, DependencyDetails.COLOR_MUTED, false);
                y += 11;
            }
            return;
        }
        String heading;
        String sub;
        int headingColor;
        int subColor;
        if (topic != null) {
            heading = topic.title;
            sub = "Связанная тема • " + topic.pill;
            headingColor = DependencyDetails.severityColor(topic);
            subColor = DependencyDetails.severityColor(topic);
        } else {
            heading = DependencyGraph.displayName(node);
            if (node.missing) {
                sub = "нет в mods" + (notEmpty(node.modId) ? " • " + node.modId : "");
            } else {
                sub = text(node.modId)
                    + (notEmpty(node.version) ? " • " + node.version.trim() : "");
            }
            headingColor = 0xFFFFFFFF;
            subColor = DependencyDetails.statusColor(node.status);
        }
        graphics.text(this.font, UiText.fit(this.font, heading, innerW), innerX, top + 4,
            headingColor, false);
        graphics.text(this.font, UiText.fit(this.font, sub, innerW), innerX, top + 14,
            subColor, false);
        graphics.fill(innerX, top + 25, innerX + innerW, top + 26, 0xFF3A434F);
        int bodyTop = top + 30;
        boolean card = node != null && node.mod != null;
        int footerH = card ? 42 : 21;
        int bodyBottom = bottom - footerH - 2;
        int bodyH = Math.max(10, bodyBottom - bodyTop);
        int lineH = 10;
        List<DependencyDetails.Line> lines = detailLines(innerW);
        int perPage = Math.max(1, bodyH / lineH);
        int pages = Math.max(1, (lines.size() + perPage - 1) / perPage);
        if (this.detailPage >= pages) {
            this.detailPage = pages - 1;
        }
        if (this.detailPage < 0) {
            this.detailPage = 0;
        }
        int from = this.detailPage * perPage;
        int to = Math.min(lines.size(), from + perPage);
        int y = bodyTop;
        for (int i = from; i < to; i++) {
            DependencyDetails.Line line = lines.get(i);
            boolean clickable = line.nodeKey != null || line.topicKey != null;
            boolean hovered = clickable && mouseX >= innerX && mouseX < innerX + innerW
                && mouseY >= y - 1 && mouseY < y + lineH - 1;
            if (hovered) {
                graphics.fill(innerX, y - 1, innerX + innerW, y + lineH - 1, 0x33FFFFFF);
            }
            graphics.text(this.font, line.text, innerX, y, line.color, false);
            if (line.nodeKey != null) {
                this.hits.add(new Hit(innerX, y - 1, innerX + innerW, y + lineH - 1,
                    "panelLink", "n:" + line.nodeKey));
            } else if (line.topicKey != null) {
                this.hits.add(new Hit(innerX, y - 1, innerX + innerW, y + lineH - 1,
                    "panelLink", "t:" + line.topicKey));
            }
            y += lineH;
        }
        if (lines.isEmpty()) {
            graphics.text(this.font, "Нет данных", innerX, bodyTop,
                DependencyDetails.COLOR_MUTED, false);
        }
        int cursor = bottom - 5;
        if (pages > 1) {
            int rowY = cursor - 14;
            drawSchemaArrow(graphics, mouseX, mouseY, innerX, rowY + 1, "◀",
                this.detailPage > 0, "panelPrev");
            drawSchemaArrow(graphics, mouseX, mouseY, innerX + innerW - 14, rowY + 1, "▶",
                this.detailPage + 1 < pages, "panelNext");
            String info = "Стр. " + (this.detailPage + 1) + " из " + pages;
            graphics.centeredText(this.font, UiText.fit(this.font, info, innerW - 40),
                innerX + innerW / 2, rowY + 3, DependencyDetails.COLOR_MUTED);
            cursor = rowY - 3;
        } else {
            cursor -= 2;
        }
        if (card) {
            int btnY = cursor - 18;
            drawPanelButton(graphics, mouseX, mouseY, innerX, btnY, innerW, 18,
                "Карточка мода", "panelCard", node.key);
        }
    }

    private void drawPanelButton(UiGraphics graphics, int mouseX, int mouseY, int x, int y,
                                 int w, int h, String label, String action, String value) {
        boolean hover = inside(mouseX, mouseY, x, y, w, h);
        graphics.fill(x, y, x + w, y + h, hover ? 0xFF33445A : 0xFF28323F);
        drawBorder(graphics, x, y, x + w, y + h, 0xFF556070);
        String fit = UiText.fit(this.font, label, w - 8);
        graphics.text(this.font, fit, x + (w - this.font.width(fit)) / 2,
            y + (h - 9) / 2, 0xFFDDDDDD, false);
        this.hits.add(new Hit(x, y, x + w, y + h, action, value));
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
        ensureModel();
        ensureActiveRows();
        clampPages();
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (hit.contains(mouseX, mouseY) && performAction(hit)) {
                return true;
            }
        }
        return false;
    }

    private boolean performAction(Hit hit) {
        String kind = hit.kind;
        if ("view".equals(kind)) {
            View next = View.valueOf(hit.value);
            if (next != this.view) {
                this.view = next;
                invalidateRows();
                ensureActiveRows();
                clampPages();
                this.rebuild();
            }
            return true;
        }
        if ("filter".equals(kind)) {
            Filter next = Filter.valueOf(hit.value);
            if (next != this.filter) {
                this.filter = next;
                this.treePage = 0;
                this.listPage = 0;
                this.forcedCollapsed.clear();
                invalidateRows();
                this.rebuild();
            }
            return true;
        }
        if ("expandAll".equals(kind)) {
            expandAll();
            return true;
        }
        if ("collapseAll".equals(kind)) {
            collapseAll();
            return true;
        }
        if ("root".equals(kind)) {
            ScreenUtil.setScreen(new DependencyRootPickerScreen(this, this.graph, this.rootKey));
            return true;
        }
        if ("toggle".equals(kind)) {
            toggleItem(hit.value);
            return true;
        }
        if ("node".equals(kind)) {
            nodeClicked(hit.value);
            return true;
        }
        if ("ref".equals(kind)) {
            if (hit.value != null) {
                revealNodeInternal(hit.value);
            }
            return true;
        }
        if ("topic".equals(kind)) {
            topicClicked(hit.value);
            return true;
        }
        if ("schemaColPrev".equals(kind)) {
            if (this.schemaColumnPage > 0) {
                this.schemaColumnPage--;
            }
            return true;
        }
        if ("schemaColNext".equals(kind)) {
            SchemaLayout layout = ensureSchemaLayout();
            if (layout != null && this.schemaColumnPage + 1 < layout.columnPages) {
                this.schemaColumnPage++;
            }
            return true;
        }
        if ("schemaRowPrev".equals(kind)) {
            if (this.schemaRowPage > 0) {
                this.schemaRowPage--;
            }
            return true;
        }
        if ("schemaRowNext".equals(kind)) {
            SchemaLayout layout = ensureSchemaLayout();
            if (layout != null && this.schemaRowPage + 1 < layout.rowPages) {
                this.schemaRowPage++;
            }
            return true;
        }
        if ("panelLink".equals(kind) && hit.value != null) {
            if (hit.value.startsWith("n:")) {
                focusNode(hit.value.substring(2));
            } else if (hit.value.startsWith("t:")) {
                selectTopic(hit.value.substring(2));
            }
            return true;
        }
        if ("panelCard".equals(kind) && hit.value != null) {
            DependencyGraph.Node node = this.graph.node(hit.value);
            if (node != null && node.mod != null) {
                ScreenUtil.setScreen(new ModCardScreen(this, this.result, this.legacyTree,
                    node.mod, this));
            }
            return true;
        }
        if ("panelPrev".equals(kind)) {
            if (this.detailPage > 0) {
                this.detailPage--;
            }
            return true;
        }
        if ("panelNext".equals(kind)) {
            this.detailPage++;
            return true;
        }
        return false;
    }

    private void nodeClicked(String nodeKey) {
        if (nodeKey == null || this.graph.node(nodeKey) == null) {
            return;
        }
        if (!this.canonicalByNodeKey.containsKey(nodeKey)) {
            focusNode(nodeKey);
            return;
        }
        this.selectedNodeKey = nodeKey;
        this.selectedTopicKey = null;
        this.detailPage = 0;
        if (!wideLayout()) {
            ScreenUtil.setScreen(new DependencyDetailScreen(this, this.graph, nodeKey, null));
        }
    }

    private void topicClicked(String topicKey) {
        if (topicKey == null || findTopic(topicKey) == null) {
            return;
        }
        this.selectedTopicKey = topicKey;
        this.selectedNodeKey = null;
        this.detailPage = 0;
        if (!wideLayout()) {
            ScreenUtil.setScreen(new DependencyDetailScreen(this, this.graph, null, topicKey));
        }
    }

    private void toggleItem(String key) {
        TreeItem item = findItemByKey(this.modelRoots, key);
        if (item == null || !item.expandable()) {
            return;
        }
        boolean active = !this.query.isEmpty() || this.filter != Filter.ALL;
        if (active) {
            if (this.forcedCollapsed.contains(key)) {
                this.forcedCollapsed.remove(key);
            } else {
                this.forcedCollapsed.add(key);
            }
        } else if (this.expanded.contains(key)) {
            this.expanded.remove(key);
        } else {
            this.expanded.add(key);
        }
        this.treeRowsDirty = true;
        ensureTreeRows();
        clampPages();
        updateNavButtons();
    }

    private TreeItem findItemByKey(List<TreeItem> items, String key) {
        if (key == null || items == null) {
            return null;
        }
        for (TreeItem item : items) {
            if (key.equals(item.key)) {
                return item;
            }
            TreeItem found = findItemByKey(item.children, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private void collectExpandable(List<TreeItem> items, Set<String> out) {
        for (TreeItem item : items) {
            if (item.expandable()) {
                out.add(item.key);
                collectExpandable(item.children, out);
            }
        }
    }

    private void expandAll() {
        Set<String> all = new HashSet<>();
        collectExpandable(this.modelRoots, all);
        this.expanded.addAll(all);
        this.forcedCollapsed.clear();
        this.treeRowsDirty = true;
        ensureTreeRows();
        clampPages();
        updateNavButtons();
    }

    private void collapseAll() {
        this.expanded.clear();
        this.forcedCollapsed.clear();
        boolean active = !this.query.isEmpty() || this.filter != Filter.ALL;
        if (active) {
            Set<String> all = new HashSet<>();
            collectExpandable(this.modelRoots, all);
            this.forcedCollapsed.addAll(all);
        }
        this.treePage = 0;
        this.treeRowsDirty = true;
        ensureTreeRows();
        clampPages();
        updateNavButtons();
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
