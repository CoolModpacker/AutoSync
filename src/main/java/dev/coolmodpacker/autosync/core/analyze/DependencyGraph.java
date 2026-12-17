package dev.coolmodpacker.autosync.core.analyze;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only dependency graph built from an {@link AnalysisResult}. Installed
 * mods become nodes, missing required dependencies become virtual nodes, and
 * edges keep the required, optional or conflict relation. Topics, shared
 * nodes and cycles are derived once and never change afterwards. The graph
 * only reads the supplied analysis and never touches the filesystem.
 */
public final class DependencyGraph {

    public enum Status {
        OK, WARN, ERROR
    }

    public enum EdgeType {
        REQUIRED, OPTIONAL, CONFLICT
    }

    public enum TopicKind {
        MISSING, CONFLICT, DUPLICATE, BROKEN, SHARED, CYCLE
    }

    public static final class Node {
        public final String key;
        public final String modId;
        public final String name;
        public final String version;
        public final String side;
        public final String loader;
        public final String file;
        public final boolean missing;
        public final boolean duplicateId;
        public final AnalysisResult.ModInfo mod;

        public boolean shared;
        public boolean inCycle;
        public Status status = Status.OK;
        public String statusText = "установлен";
        public String note = "";

        private final List<Edge> outgoing = new ArrayList<>();
        private final List<Edge> incoming = new ArrayList<>();
        private final List<Topic> topics = new ArrayList<>();

        private Node(String key, String modId, String name, String version, String side,
                     String loader, String file, boolean missing, boolean duplicateId,
                     AnalysisResult.ModInfo mod) {
            this.key = key;
            this.modId = modId;
            this.name = name == null || name.trim().isEmpty() ? modId : name;
            this.version = version;
            this.side = side == null || side.trim().isEmpty() ? "unknown" : side;
            this.loader = loader;
            this.file = file;
            this.missing = missing;
            this.duplicateId = duplicateId;
            this.mod = mod;
        }

        public List<Edge> dependencies() {
            return Collections.unmodifiableList(this.outgoing);
        }

        public List<Edge> dependents() {
            return Collections.unmodifiableList(this.incoming);
        }

        public List<Topic> topics() {
            return Collections.unmodifiableList(this.topics);
        }

        public boolean hasProblem() {
            return this.status != Status.OK;
        }
    }

    public static final class Edge {
        public final Node from;
        public final Node to;
        public final EdgeType type;
        public final String versionRange;
        public final String side;
        public final String declaredType;
        public boolean cycle;

        private Edge(Node from, Node to, EdgeType type, String versionRange,
                     String side, String declaredType) {
            this.from = from;
            this.to = to;
            this.type = type;
            this.versionRange = versionRange;
            this.side = side;
            this.declaredType = declaredType;
        }

        public boolean isProblem() {
            return this.type == EdgeType.CONFLICT || this.cycle || this.to.missing;
        }
    }

    public static final class Topic {
        public final String key;
        public final TopicKind kind;
        public final String title;
        public final String note;
        public final Status severity;
        public final String pill;
        public final List<Node> nodes;

        private Topic(String key, TopicKind kind, String title, String note,
                      Status severity, String pill, List<Node> nodes) {
            this.key = key;
            this.kind = kind;
            this.title = title;
            this.note = note;
            this.severity = severity;
            this.pill = pill;
            this.nodes = Collections.unmodifiableList(new ArrayList<>(nodes));
        }

        public boolean isProblem() {
            return this.severity != Status.OK;
        }
    }

    private List<Node> nodes = Collections.emptyList();
    private List<Node> installed = Collections.emptyList();
    private List<Node> missingNodes = Collections.emptyList();
    private List<Edge> edges = Collections.emptyList();
    private List<Topic> topics = Collections.emptyList();
    private List<Node> forestRoots = Collections.emptyList();
    private Map<String, Node> byKey = Collections.emptyMap();
    private int sharedCount;
    private int problemCount;

    private DependencyGraph() {
    }

    public static DependencyGraph build(AnalysisResult result) {
        DependencyGraph graph = new DependencyGraph();
        new Builder(graph, result).run();
        return graph;
    }

    public List<Node> nodes() {
        return this.nodes;
    }

    public List<Node> installedNodes() {
        return this.installed;
    }

    public List<Node> missingNodes() {
        return this.missingNodes;
    }

    public List<Edge> edges() {
        return this.edges;
    }

    public List<Topic> topics() {
        return this.topics;
    }

    public List<Node> forestRoots() {
        return this.forestRoots;
    }

    public Node node(String key) {
        return key == null ? null : this.byKey.get(key);
    }

    public int sharedCount() {
        return this.sharedCount;
    }

    public int problemCount() {
        return this.problemCount;
    }

    public int requiredEdges() {
        int count = 0;
        for (Edge edge : this.edges) {
            if (edge.type == EdgeType.REQUIRED) {
                count++;
            }
        }
        return count;
    }

    public int optionalEdges() {
        int count = 0;
        for (Edge edge : this.edges) {
            if (edge.type == EdgeType.OPTIONAL) {
                count++;
            }
        }
        return count;
    }

    public static String keyOf(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    public static String displayName(Node node) {
        if (node == null) {
            return "";
        }
        if (node.name != null && !node.name.trim().isEmpty()) {
            return node.name;
        }
        if (node.modId != null && !node.modId.trim().isEmpty()) {
            return node.modId;
        }
        return node.file == null ? "" : node.file;
    }

    public static String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static boolean same(String first, String second) {
        return first != null && second != null && first.equalsIgnoreCase(second);
    }

    private static final class Builder {
        private final DependencyGraph graph;
        private final AnalysisResult result;
        private final List<Node> installed = new ArrayList<>();
        private final List<Node> missing = new ArrayList<>();
        private final Map<String, Node> missingByModId = new LinkedHashMap<>();
        private final Map<String, List<Node>> byModId = new LinkedHashMap<>();
        private final Map<String, List<AnalysisResult.Issue>> issuesByFile = new HashMap<>();
        private final List<Edge> edges = new ArrayList<>();
        private final Map<String, List<String>> conflictWith = new HashMap<>();
        private final Map<String, Set<String>> missingNeeded = new HashMap<>();
        private final Map<String, Set<String>> sharedConsumers = new HashMap<>();
        private final List<Topic> topics = new ArrayList<>();
        private final Set<String> topicKeys = new HashSet<>();

        private Builder(DependencyGraph graph, AnalysisResult result) {
            this.graph = graph;
            this.result = result;
        }

        private void run() {
            indexIssues();
            indexMods();
            buildEdges();
            markCycles();
            markShared();
            addBuiltInTopics();
            applyStatuses();
            finish();
        }

        private void indexIssues() {
            if (this.result == null || this.result.issues == null) {
                return;
            }
            for (AnalysisResult.Issue issue : this.result.issues) {
                if (issue == null || issue.file == null) {
                    continue;
                }
                List<AnalysisResult.Issue> list = this.issuesByFile.get(issue.file);
                if (list == null) {
                    list = new ArrayList<>();
                    this.issuesByFile.put(issue.file, list);
                }
                list.add(issue);
            }
        }

        private void indexMods() {
            List<AnalysisResult.ModInfo> source = new ArrayList<>();
            if (this.result != null && this.result.mods != null) {
                for (AnalysisResult.ModInfo mod : this.result.mods) {
                    if (mod != null) {
                        source.add(mod);
                    }
                }
            }
            Collections.sort(source, new Comparator<AnalysisResult.ModInfo>() {
                @Override
                public int compare(AnalysisResult.ModInfo first, AnalysisResult.ModInfo second) {
                    int byName = modName(first).compareToIgnoreCase(modName(second));
                    if (byName != 0) {
                        return byName;
                    }
                    return text(first.file).compareToIgnoreCase(text(second.file));
                }
            });
            Map<String, Integer> idCounts = new LinkedHashMap<>();
            for (AnalysisResult.ModInfo mod : source) {
                String id = keyOf(mod.modId);
                if (id != null) {
                    Integer count = idCounts.get(id);
                    idCounts.put(id, count == null ? 1 : count + 1);
                }
            }
            Set<String> usedKeys = new HashSet<>();
            int index = 0;
            for (AnalysisResult.ModInfo mod : source) {
                index++;
                String modId = clean(mod.modId);
                String idKey = keyOf(modId);
                String file = clean(mod.file);
                String fileKey = file == null ? "" : file.toLowerCase(Locale.ROOT);
                String baseKey = idKey == null ? "file:" + fileKey + ":" + index
                    : "mod:" + idKey + ":" + fileKey;
                String key = baseKey;
                if (!usedKeys.add(key)) {
                    key = baseKey + ":" + index;
                    usedKeys.add(key);
                }
                boolean duplicate = idKey != null && idCounts.get(idKey) != null
                    && idCounts.get(idKey) > 1;
                String name = clean(mod.name);
                if (name == null) {
                    name = modId != null ? modId : (file != null ? file : "Файл " + index);
                }
                Node node = new Node(key, modId, name, clean(mod.version), clean(mod.side),
                    clean(mod.loader), file, false, duplicate, mod);
                this.installed.add(node);
                if (idKey != null) {
                    List<Node> group = this.byModId.get(idKey);
                    if (group == null) {
                        group = new ArrayList<>();
                        this.byModId.put(idKey, group);
                    }
                    group.add(node);
                }
            }
        }

        private Node missingNode(String rawModId) {
            String idKey = keyOf(rawModId);
            if (idKey == null) {
                return null;
            }
            Node existing = this.missingByModId.get(idKey);
            if (existing != null) {
                return existing;
            }
            String id = clean(rawModId);
            Node node = new Node("missing:" + idKey, id, id, null, null, null, null,
                true, false, null);
            this.missing.add(node);
            this.missingByModId.put(idKey, node);
            return node;
        }

        private Edge addEdge(Node from, Node to, EdgeType type, String range,
                             String side, String declaredType) {
            Edge edge = new Edge(from, to, type, clean(range), clean(side), clean(declaredType));
            this.edges.add(edge);
            from.outgoing.add(edge);
            to.incoming.add(edge);
            return edge;
        }

        private void buildEdges() {
            for (Node source : this.installed) {
                AnalysisResult.ModInfo mod = source.mod;
                if (mod == null) {
                    continue;
                }
                String sourceId = keyOf(source.modId);
                Map<String, PendingDep> chosen = new LinkedHashMap<>();
                if (mod.dependencies != null) {
                    for (AnalysisResult.Dependency dependency : mod.dependencies) {
                        if (dependency == null) {
                            continue;
                        }
                        String targetId = keyOf(dependency.modId);
                        if (targetId == null || targetId.equals(sourceId)
                            || Analyzer.isBuiltin(targetId)
                            || "incompatible".equalsIgnoreCase(dependency.type)) {
                            continue;
                        }
                        boolean optional = DependencyTree.isOptional(dependency);
                        EdgeType type = optional ? EdgeType.OPTIONAL : EdgeType.REQUIRED;
                        List<Node> targets = this.byModId.get(targetId);
                        if (targets != null && !targets.isEmpty()) {
                            Node target = targets.get(0);
                            if (target == source) {
                                continue;
                            }
                            PendingDep existing = chosen.get(target.key);
                            if (existing == null
                                || (existing.type == EdgeType.OPTIONAL
                                    && type == EdgeType.REQUIRED)) {
                                chosen.put(target.key, new PendingDep(target, type,
                                    clean(dependency.versionRange), clean(dependency.side),
                                    clean(dependency.type)));
                            }
                        } else if (!optional) {
                            Node target = missingNode(dependency.modId);
                            if (target != null && !chosen.containsKey(target.key)) {
                                chosen.put(target.key, new PendingDep(target, EdgeType.REQUIRED,
                                    clean(dependency.versionRange), clean(dependency.side),
                                    clean(dependency.type)));
                            }
                        }
                    }
                }
                for (PendingDep pending : chosen.values()) {
                    addEdge(source, pending.target, pending.type, pending.range,
                        pending.side, pending.declared);
                    if (pending.target.missing) {
                        Set<String> needed = this.missingNeeded.get(source.key);
                        if (needed == null) {
                            needed = new LinkedHashSet<>();
                            this.missingNeeded.put(source.key, needed);
                        }
                        needed.add(pending.target.modId);
                    }
                }
                if (mod.breaks != null) {
                    Set<String> seen = new HashSet<>();
                    for (AnalysisResult.Dependency conflict : mod.breaks) {
                        if (conflict == null) {
                            continue;
                        }
                        String targetId = keyOf(conflict.modId);
                        if (targetId == null || targetId.equals(sourceId)
                            || Analyzer.isBuiltin(targetId)) {
                            continue;
                        }
                        List<Node> targets = this.byModId.get(targetId);
                        if (targets == null || targets.isEmpty()) {
                            continue;
                        }
                        Node target = targets.get(0);
                        if (target == source || !seen.add(target.key)) {
                            continue;
                        }
                        addEdge(source, target, EdgeType.CONFLICT, conflict.versionRange,
                            conflict.side, conflict.type);
                        addConflict(source, target);
                        addConflict(target, source);
                    }
                }
            }
        }

        private void addConflict(Node node, Node other) {
            List<String> list = this.conflictWith.get(node.key);
            if (list == null) {
                list = new ArrayList<>();
                this.conflictWith.put(node.key, list);
            }
            String name = DependencyGraph.displayName(other);
            if (!list.contains(name)) {
                list.add(name);
            }
        }

        private void markCycles() {
            Map<String, Set<String>> reachCache = new HashMap<>();
            for (Edge edge : this.edges) {
                if (edge.type == EdgeType.CONFLICT) {
                    continue;
                }
                Set<String> reachable = reachCache.get(edge.to.key);
                if (reachable == null) {
                    reachable = reachableFrom(edge.to);
                    reachCache.put(edge.to.key, reachable);
                }
                if (reachable.contains(edge.from.key)) {
                    edge.cycle = true;
                    edge.from.inCycle = true;
                    edge.to.inCycle = true;
                }
            }
        }

        private Set<String> reachableFrom(Node start) {
            Set<String> seen = new HashSet<>();
            Deque<Node> queue = new ArrayDeque<>();
            seen.add(start.key);
            queue.add(start);
            while (!queue.isEmpty()) {
                Node current = queue.poll();
                for (Edge edge : current.outgoing) {
                    if (edge.type != EdgeType.CONFLICT && seen.add(edge.to.key)) {
                        queue.add(edge.to);
                    }
                }
            }
            return seen;
        }

        private void markShared() {
            for (Edge edge : this.edges) {
                if (edge.type == EdgeType.CONFLICT || edge.from.missing
                    || edge.from.key.equals(edge.to.key)) {
                    continue;
                }
                Set<String> consumers = this.sharedConsumers.get(edge.to.key);
                if (consumers == null) {
                    consumers = new LinkedHashSet<>();
                    this.sharedConsumers.put(edge.to.key, consumers);
                }
                consumers.add(edge.from.key);
            }
            for (Node node : this.installed) {
                Set<String> consumers = this.sharedConsumers.get(node.key);
                node.shared = consumers != null && consumers.size() >= 2;
            }
            for (Node node : this.missing) {
                Set<String> consumers = this.sharedConsumers.get(node.key);
                node.shared = consumers != null && consumers.size() >= 2;
            }
        }

        private void addBuiltInTopics() {
            List<Node> all = allNodes();
            Map<String, Node> nodeByKey = new HashMap<>();
            for (Node node : all) {
                nodeByKey.put(node.key, node);
            }
            addMissingTopics();
            addConflictTopics();
            addDuplicateTopics();
            addCycleTopics();
            addSharedTopics(nodeByKey);
            addFileTopics();
        }

        private List<Node> allNodes() {
            List<Node> all = new ArrayList<>(this.installed);
            all.addAll(this.missing);
            return all;
        }

        private void addMissingTopics() {
            List<Node> sorted = new ArrayList<>(this.missing);
            Collections.sort(sorted, new Comparator<Node>() {
                @Override
                public int compare(Node first, Node second) {
                    return DependencyGraph.displayName(first)
                        .compareToIgnoreCase(DependencyGraph.displayName(second));
                }
            });
            for (Node node : sorted) {
                Set<String> names = new LinkedHashSet<>();
                Set<String> ranges = new LinkedHashSet<>();
                List<Node> related = new ArrayList<>();
                related.add(node);
                for (Edge edge : node.incoming) {
                    if (edge.type != EdgeType.REQUIRED) {
                        continue;
                    }
                    names.add(DependencyGraph.displayName(edge.from));
                    if (edge.versionRange != null) {
                        ranges.add(edge.versionRange);
                    }
                    if (!related.contains(edge.from)) {
                        related.add(edge.from);
                    }
                }
                String note = names.isEmpty() ? "Зависимость не установлена"
                    : "Требуется: " + join(names);
                if (!ranges.isEmpty()) {
                    note += " • версия: " + join(ranges);
                }
                String id = node.modId == null ? node.name : node.modId;
                addTopic(new Topic("missing:" + keyOf(id), TopicKind.MISSING,
                    "Нет зависимости: " + id, note, Status.ERROR, "ошибка", related));
            }
        }

        private void addConflictTopics() {
            Map<String, List<Edge>> pairs = new LinkedHashMap<>();
            for (Edge edge : this.edges) {
                if (edge.type != EdgeType.CONFLICT) {
                    continue;
                }
                String pair = edge.from.key.compareTo(edge.to.key) <= 0
                    ? edge.from.key + "|" + edge.to.key
                    : edge.to.key + "|" + edge.from.key;
                List<Edge> list = pairs.get(pair);
                if (list == null) {
                    list = new ArrayList<>();
                    pairs.put(pair, list);
                }
                list.add(edge);
            }
            for (Map.Entry<String, List<Edge>> entry : pairs.entrySet()) {
                List<Edge> list = entry.getValue();
                Edge first = list.get(0);
                List<Node> related = new ArrayList<>();
                related.add(first.from);
                if (!related.contains(first.to)) {
                    related.add(first.to);
                }
                Set<String> notes = new LinkedHashSet<>();
                for (Edge edge : list) {
                    if (!related.contains(edge.from)) {
                        related.add(edge.from);
                    }
                    if (!related.contains(edge.to)) {
                        related.add(edge.to);
                    }
                    String note = DependencyGraph.displayName(edge.from) + " несовместим с "
                        + DependencyGraph.displayName(edge.to);
                    if (edge.versionRange != null) {
                        note += " (" + edge.versionRange + ")";
                    }
                    notes.add(note);
                }
                addTopic(new Topic("conflict:" + entry.getKey(), TopicKind.CONFLICT,
                    "Конфликт: " + DependencyGraph.displayName(first.from) + " и "
                        + DependencyGraph.displayName(first.to),
                    join(notes), Status.ERROR, "конфликт", related));
            }
        }

        private void addDuplicateTopics() {
            for (Map.Entry<String, List<Node>> entry : this.byModId.entrySet()) {
                List<Node> group = entry.getValue();
                if (group == null || group.size() < 2) {
                    continue;
                }
                Set<String> files = new LinkedHashSet<>();
                for (Node node : group) {
                    files.add(node.file == null ? DependencyGraph.displayName(node) : node.file);
                }
                Node first = group.get(0);
                String id = first.modId == null ? entry.getKey() : first.modId;
                addTopic(new Topic("duplicate:" + entry.getKey(), TopicKind.DUPLICATE,
                    "Дубликат modId: " + id, "Файлы: " + join(files),
                    Status.ERROR, "дубликат", group));
            }
        }

        private void addCycleTopics() {
            Map<String, String> parent = new HashMap<>();
            Set<String> cycleNodes = new LinkedHashSet<>();
            for (Edge edge : this.edges) {
                if (!edge.cycle) {
                    continue;
                }
                cycleNodes.add(edge.from.key);
                cycleNodes.add(edge.to.key);
                union(parent, edge.from.key, edge.to.key);
            }
            if (cycleNodes.isEmpty()) {
                return;
            }
            Map<String, List<Node>> groups = new LinkedHashMap<>();
            Map<String, Node> lookup = new HashMap<>();
            for (Node node : allNodes()) {
                lookup.put(node.key, node);
            }
            for (String key : cycleNodes) {
                Node node = lookup.get(key);
                if (node == null) {
                    continue;
                }
                String root = find(parent, key);
                List<Node> group = groups.get(root);
                if (group == null) {
                    group = new ArrayList<>();
                    groups.put(root, group);
                }
                group.add(node);
            }
            int index = 0;
            for (Map.Entry<String, List<Node>> entry : groups.entrySet()) {
                index++;
                List<Node> group = entry.getValue();
                Collections.sort(group, new Comparator<Node>() {
                    @Override
                    public int compare(Node first, Node second) {
                        return DependencyGraph.displayName(first)
                            .compareToIgnoreCase(DependencyGraph.displayName(second));
                    }
                });
                Set<String> names = new LinkedHashSet<>();
                for (Node node : group) {
                    names.add(DependencyGraph.displayName(node));
                }
                addTopic(new Topic("cycle:" + index, TopicKind.CYCLE,
                    "Цикл зависимостей",
                    "Моды ссылаются друг на друга: " + join(names),
                    Status.WARN, "цикл", group));
            }
        }

        private void addSharedTopics(Map<String, Node> nodeByKey) {
            for (Node node : allNodes()) {
                if (!node.shared) {
                    continue;
                }
                Set<String> consumers = this.sharedConsumers.get(node.key);
                if (consumers == null || consumers.size() < 2) {
                    continue;
                }
                Set<String> names = new LinkedHashSet<>();
                List<Node> related = new ArrayList<>();
                related.add(node);
                for (String key : consumers) {
                    Node source = nodeByKey.get(key);
                    if (source != null) {
                        names.add(DependencyGraph.displayName(source));
                        if (!related.contains(source)) {
                            related.add(source);
                        }
                    }
                }
                addTopic(new Topic("shared:" + node.key, TopicKind.SHARED,
                    "Общая зависимость: " + DependencyGraph.displayName(node),
                    "Нужна модам: " + join(names), Status.OK, "общая", related));
            }
        }

        private void addFileTopics() {
            for (Node node : this.installed) {
                Set<String> messages = new LinkedHashSet<>();
                boolean error = false;
                boolean warn = false;
                if (node.mod != null && clean(node.mod.error) != null) {
                    String modError = clean(node.mod.error);
                    if ("Нет метаданных мода".equalsIgnoreCase(modError)) {
                        warn = true;
                    } else {
                        error = true;
                    }
                    messages.add(modError);
                }
                for (AnalysisResult.Issue issue : issuesFor(node.file)) {
                    if (issue == null) {
                        continue;
                    }
                    String type = issue.type == null ? "" : issue.type;
                    if ("missing-dependency".equalsIgnoreCase(type)
                        || "conflict".equalsIgnoreCase(type)
                        || "duplicate-id".equalsIgnoreCase(type)) {
                        continue;
                    }
                    if ("error".equalsIgnoreCase(issue.severity)) {
                        error = true;
                    } else if ("warn".equalsIgnoreCase(issue.severity)) {
                        warn = true;
                    }
                    if (issue.message != null && !issue.message.trim().isEmpty()) {
                        messages.add(issue.message.trim());
                    }
                }
                if (messages.isEmpty()) {
                    continue;
                }
                List<Node> related = new ArrayList<>();
                related.add(node);
                String file = node.file == null ? DependencyGraph.displayName(node) : node.file;
                addTopic(new Topic("file:" + node.key, TopicKind.BROKEN,
                    "Проблема с файлом: " + file, join(messages),
                    error ? Status.ERROR : (warn ? Status.WARN : Status.OK),
                    error ? "ошибка" : "предупреждение", related));
            }
        }

        private void addTopic(Topic topic) {
            if (!this.topicKeys.add(topic.key)) {
                return;
            }
            this.topics.add(topic);
            for (Node node : topic.nodes) {
                if (!node.topics.contains(topic)) {
                    node.topics.add(topic);
                }
            }
        }

        private static String find(Map<String, String> parent, String key) {
            String current = key;
            String root = parent.get(current);
            while (root != null && !root.equals(current)) {
                current = root;
                root = parent.get(current);
            }
            return current;
        }

        private static void union(Map<String, String> parent, String first, String second) {
            String a = find(parent, first);
            String b = find(parent, second);
            if (!a.equals(b)) {
                parent.put(b, a);
            }
        }

        private void applyStatuses() {
            for (Node node : this.installed) {
                resolveInstalled(node);
            }
            for (Node node : this.missing) {
                node.status = Status.ERROR;
                node.statusText = "отсутствует";
                node.note = "Зависимость не установлена";
            }
        }

        private void resolveInstalled(Node node) {
            Set<String> notes = new LinkedHashSet<>();
            boolean fileError = false;
            boolean fileWarn = false;
            if (node.mod != null && clean(node.mod.error) != null) {
                String modError = clean(node.mod.error);
                if ("Нет метаданных мода".equalsIgnoreCase(modError)) {
                    fileWarn = true;
                } else {
                    fileError = true;
                }
                notes.add(modError);
            }
            for (AnalysisResult.Issue issue : issuesFor(node.file)) {
                if (issue == null) {
                    continue;
                }
                String type = issue.type == null ? "" : issue.type;
                if ("missing-dependency".equalsIgnoreCase(type)
                    || "conflict".equalsIgnoreCase(type)
                    || "duplicate-id".equalsIgnoreCase(type)) {
                    continue;
                }
                if ("error".equalsIgnoreCase(issue.severity)) {
                    fileError = true;
                } else if ("warn".equalsIgnoreCase(issue.severity)) {
                    fileWarn = true;
                }
                if (issue.message != null && !issue.message.trim().isEmpty()) {
                    notes.add(issue.message.trim());
                }
            }
            List<String> conflicts = this.conflictWith.get(node.key);
            boolean conflict = conflicts != null && !conflicts.isEmpty();
            if (conflict) {
                notes.add("Конфликт с: " + join(conflicts));
            }
            Set<String> needed = this.missingNeeded.get(node.key);
            boolean needs = needed != null && !needed.isEmpty();
            if (needs) {
                notes.add("Не хватает: " + join(needed));
            }
            if (node.duplicateId) {
                List<Node> group = node.modId == null ? null
                    : this.byModId.get(keyOf(node.modId));
                if (group != null && group.size() > 1) {
                    Set<String> files = new LinkedHashSet<>();
                    for (Node member : group) {
                        files.add(member.file == null
                            ? DependencyGraph.displayName(member) : member.file);
                    }
                    notes.add("Файлы с одним modId: " + join(files));
                }
            }
            if (node.inCycle) {
                notes.add("Цикл зависимостей");
            }
            if (node.duplicateId) {
                node.status = Status.ERROR;
                node.statusText = "дубликат modId";
            } else if (fileError) {
                node.status = Status.ERROR;
                node.statusText = "ошибка файла";
            } else if (conflict) {
                node.status = Status.ERROR;
                node.statusText = "конфликт";
            } else if (needs) {
                node.status = Status.ERROR;
                node.statusText = "нет зависимости";
            } else if (node.inCycle) {
                node.status = Status.WARN;
                node.statusText = "цикл";
            } else if (fileWarn) {
                node.status = Status.WARN;
                node.statusText = "предупреждение";
            } else {
                node.status = Status.OK;
                node.statusText = "установлен";
            }
            node.note = notes.isEmpty()
                ? "Установленный мод. Связи взяты из метаданных анализа."
                : join(notes);
        }

        private List<AnalysisResult.Issue> issuesFor(String file) {
            if (file == null) {
                return Collections.emptyList();
            }
            List<AnalysisResult.Issue> list = this.issuesByFile.get(file);
            return list == null ? Collections.<AnalysisResult.Issue>emptyList() : list;
        }

        private void finish() {
            Collections.sort(this.missing, new Comparator<Node>() {
                @Override
                public int compare(Node first, Node second) {
                    return DependencyGraph.displayName(first)
                        .compareToIgnoreCase(DependencyGraph.displayName(second));
                }
            });
            Comparator<Topic> topicOrder = new Comparator<Topic>() {
                @Override
                public int compare(Topic first, Topic second) {
                    int bySeverity = severityRank(second.severity) - severityRank(first.severity);
                    if (bySeverity != 0) {
                        return bySeverity;
                    }
                    return first.title.compareToIgnoreCase(second.title);
                }
            };
            for (Node node : allNodes()) {
                Collections.sort(node.topics, topicOrder);
            }
            Collections.sort(this.topics, topicOrder);
            List<Node> all = allNodes();
            Map<String, Node> lookup = new LinkedHashMap<>();
            for (Node node : all) {
                lookup.put(node.key, node);
            }
            this.graph.nodes = Collections.unmodifiableList(all);
            this.graph.installed = Collections.unmodifiableList(this.installed);
            this.graph.missingNodes = Collections.unmodifiableList(this.missing);
            this.graph.edges = Collections.unmodifiableList(this.edges);
            this.graph.topics = Collections.unmodifiableList(this.topics);
            this.graph.byKey = Collections.unmodifiableMap(lookup);
            int shared = 0;
            for (Node node : all) {
                if (node.shared) {
                    shared++;
                }
            }
            this.graph.sharedCount = shared;
            int problems = 0;
            for (Topic topic : this.topics) {
                if (topic.isProblem()) {
                    problems++;
                }
            }
            this.graph.problemCount = problems;
            this.graph.forestRoots = Collections.unmodifiableList(computeForestRoots());
        }

        private List<Node> computeForestRoots() {
            List<Node> roots = new ArrayList<>();
            for (Node node : this.installed) {
                boolean hasParent = false;
                for (Edge edge : node.incoming) {
                    if (edge.type == EdgeType.CONFLICT) {
                        continue;
                    }
                    if (edge.from != node && !edge.from.missing) {
                        hasParent = true;
                        break;
                    }
                }
                if (!hasParent) {
                    roots.add(node);
                }
            }
            Collections.sort(roots, new Comparator<Node>() {
                @Override
                public int compare(Node first, Node second) {
                    int left = reachableCount(first);
                    int right = reachableCount(second);
                    if (left != right) {
                        return right - left;
                    }
                    int byName = DependencyGraph.displayName(first)
                        .compareToIgnoreCase(DependencyGraph.displayName(second));
                    if (byName != 0) {
                        return byName;
                    }
                    return text(first.file).compareToIgnoreCase(text(second.file));
                }
            });
            Set<String> visited = new HashSet<>();
            for (Node root : roots) {
                traverse(root, visited);
            }
            List<Node> remaining = new ArrayList<>();
            for (Node node : this.installed) {
                if (!visited.contains(node.key)) {
                    remaining.add(node);
                }
            }
            Collections.sort(remaining, new Comparator<Node>() {
                @Override
                public int compare(Node first, Node second) {
                    int byName = DependencyGraph.displayName(first)
                        .compareToIgnoreCase(DependencyGraph.displayName(second));
                    return byName != 0 ? byName
                        : text(first.file).compareToIgnoreCase(text(second.file));
                }
            });
            for (Node node : remaining) {
                if (visited.contains(node.key)) {
                    continue;
                }
                roots.add(node);
                traverse(node, visited);
            }
            return roots;
        }

        private int reachableCount(Node start) {
            Set<String> visited = new HashSet<>();
            traverse(start, visited);
            return visited.size();
        }

        private void traverse(Node start, Set<String> visited) {
            Deque<Node> queue = new ArrayDeque<>();
            if (!visited.add(start.key)) {
                return;
            }
            queue.add(start);
            while (!queue.isEmpty()) {
                Node current = queue.poll();
                for (Edge edge : current.outgoing) {
                    if (edge.type != EdgeType.CONFLICT && visited.add(edge.to.key)) {
                        queue.add(edge.to);
                    }
                }
            }
        }

        private static int severityRank(Status status) {
            if (status == Status.ERROR) {
                return 2;
            }
            return status == Status.WARN ? 1 : 0;
        }

        private static String modName(AnalysisResult.ModInfo mod) {
            if (mod == null) {
                return "";
            }
            String name = clean(mod.name);
            if (name != null) {
                return name;
            }
            String id = clean(mod.modId);
            if (id != null) {
                return id;
            }
            return text(mod.file);
        }

        private static String text(String value) {
            return value == null ? "" : value;
        }

        private static String join(Iterable<String> values) {
            StringBuilder builder = new StringBuilder();
            for (String value : values) {
                if (value == null || value.trim().isEmpty()) {
                    continue;
                }
                if (builder.length() > 0) {
                    builder.append(", ");
                }
                builder.append(value.trim());
            }
            return builder.toString();
        }

        private static final class PendingDep {
            final Node target;
            final EdgeType type;
            final String range;
            final String side;
            final String declared;

            PendingDep(Node target, EdgeType type, String range, String side, String declared) {
                this.target = target;
                this.type = type;
                this.range = range;
                this.side = side;
                this.declared = declared;
            }
        }
    }
}
