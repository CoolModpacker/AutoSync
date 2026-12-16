package dev.coolmodpacker.autosync.core.analyze;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reverse dependency tree: base mods are roots, and their children are the
 * mods that require them. A shared mod is expanded once and shown as a
 * reference under later parents. Cycles are cut with a marked reference.
 */
public final class DependencyTree {

    private final Map<String, AnalysisResult.ModInfo> mods = new LinkedHashMap<>();
    private final Map<String, List<Dependent>> dependents = new LinkedHashMap<>();
    private final Set<String> hasInstalledDependency = new HashSet<>();
    private final Set<String> missingFiles = new HashSet<>();

    public final List<Node> roots = new ArrayList<>();
    public final List<AnalysisResult.ModInfo> orphans = new ArrayList<>();

    private DependencyTree() {
    }

    public static DependencyTree build(AnalysisResult result) {
        DependencyTree tree = new DependencyTree();
        if (result == null || result.mods == null) {
            return tree;
        }
        for (AnalysisResult.ModInfo mod : result.mods) {
            String key = key(mod == null ? null : mod.modId);
            if (key != null && !tree.mods.containsKey(key)) {
                tree.mods.put(key, mod);
            }
        }
        for (AnalysisResult.MissingDependency missing : result.missingDependencies) {
            if (missing != null && missing.file != null) {
                tree.missingFiles.add(missing.file);
            }
        }
        for (AnalysisResult.ModInfo mod : result.mods) {
            String owner = key(mod == null ? null : mod.modId);
            if (owner == null) {
                continue;
            }
            for (AnalysisResult.Dependency dependency : mod.dependencies) {
                if (dependency == null || dependency.modId == null
                    || Analyzer.isBuiltin(dependency.modId)
                    || isIncompatible(dependency)) {
                    continue;
                }
                String target = key(dependency.modId);
                if (target == null || target.equals(owner) || !tree.mods.containsKey(target)) {
                    continue;
                }
                tree.hasInstalledDependency.add(owner);
                tree.addDependent(target, mod, dependency);
            }
        }

        List<AnalysisResult.ModInfo> normalRoots = new ArrayList<>();
        for (AnalysisResult.ModInfo mod : tree.mods.values()) {
            String key = key(mod.modId);
            if (key == null || tree.hasInstalledDependency.contains(key)) {
                continue;
            }
            List<Dependent> list = tree.dependents.get(key);
            boolean hasDependents = list != null && !list.isEmpty();
            if (hasDependents || tree.missingFiles.contains(mod.file)) {
                normalRoots.add(mod);
            } else {
                tree.orphans.add(mod);
            }
        }
        Collections.sort(normalRoots, new Comparator<AnalysisResult.ModInfo>() {
            @Override
            public int compare(AnalysisResult.ModInfo first, AnalysisResult.ModInfo second) {
                int left = tree.dependentCount(first.modId);
                int right = tree.dependentCount(second.modId);
                if (left != right) {
                    return right - left;
                }
                return displayName(first).compareToIgnoreCase(displayName(second));
            }
        });
        Collections.sort(tree.orphans, new Comparator<AnalysisResult.ModInfo>() {
            @Override
            public int compare(AnalysisResult.ModInfo first, AnalysisResult.ModInfo second) {
                return displayName(first).compareToIgnoreCase(displayName(second));
            }
        });

        Set<String> emitted = new LinkedHashSet<>();
        for (AnalysisResult.ModInfo mod : normalRoots) {
            tree.roots.add(tree.visit(mod, false, new ArrayList<String>(), emitted));
        }
        for (AnalysisResult.ModInfo mod : tree.mods.values()) {
            String key = key(mod.modId);
            if (key != null && !emitted.contains(key) && !tree.orphans.contains(mod)) {
                tree.roots.add(tree.visit(mod, false, new ArrayList<String>(), emitted));
            }
        }
        return tree;
    }

    public List<Dependent> dependentsOf(String modId) {
        String key = key(modId);
        List<Dependent> list = key == null ? null : this.dependents.get(key);
        return list == null ? Collections.<Dependent>emptyList() : list;
    }

    public static boolean isOptional(AnalysisResult.Dependency dependency) {
        if (dependency == null || "incompatible".equalsIgnoreCase(dependency.type)) {
            return false;
        }
        return !dependency.mandatory
            || "optional".equalsIgnoreCase(dependency.type)
            || "recommends".equalsIgnoreCase(dependency.type)
            || "suggests".equalsIgnoreCase(dependency.type);
    }

    public static String displayName(AnalysisResult.ModInfo mod) {
        if (mod == null) {
            return "";
        }
        if (mod.name != null && !mod.name.trim().isEmpty()) {
            return mod.name;
        }
        if (mod.modId != null && !mod.modId.trim().isEmpty()) {
            return mod.modId;
        }
        return mod.file == null ? "" : mod.file;
    }

    public static String key(String modId) {
        if (modId == null || modId.trim().isEmpty()) {
            return null;
        }
        return modId.trim().toLowerCase(Locale.ROOT);
    }

    private void addDependent(String target, AnalysisResult.ModInfo mod,
                              AnalysisResult.Dependency dependency) {
        List<Dependent> list = this.dependents.get(target);
        if (list == null) {
            list = new ArrayList<>();
            this.dependents.put(target, list);
        }
        String owner = key(mod.modId);
        boolean optional = isOptional(dependency);
        for (int i = 0; i < list.size(); i++) {
            Dependent existing = list.get(i);
            if (key(existing.mod.modId).equals(owner)) {
                if (existing.optional != optional && !optional) {
                    list.set(i, new Dependent(mod, dependency, false));
                }
                return;
            }
        }
        list.add(new Dependent(mod, dependency, optional));
    }

    private Node visit(AnalysisResult.ModInfo mod, boolean optional, List<String> path,
                       Set<String> emitted) {
        Node node = new Node(mod, optional);
        String key = key(mod.modId);
        if (key == null) {
            return node;
        }
        if (path.contains(key)) {
            node.reference = true;
            node.cycle = true;
            return node;
        }
        if (!emitted.add(key)) {
            node.reference = true;
            return node;
        }
        path.add(key);
        List<Dependent> list = this.dependents.get(key);
        if (list != null) {
            List<Dependent> children = new ArrayList<>(list);
            Collections.sort(children, new Comparator<Dependent>() {
                @Override
                public int compare(Dependent first, Dependent second) {
                    return displayName(first.mod).compareToIgnoreCase(displayName(second.mod));
                }
            });
            for (Dependent dependent : children) {
                node.children.add(visit(dependent.mod, dependent.optional, path, emitted));
            }
        }
        path.remove(path.size() - 1);
        return node;
    }

    private int dependentCount(String modId) {
        List<Dependent> list = dependentsOf(modId);
        return list == null ? 0 : list.size();
    }

    private static boolean isIncompatible(AnalysisResult.Dependency dependency) {
        return "incompatible".equalsIgnoreCase(dependency.type);
    }

    public static final class Dependent {
        public final AnalysisResult.ModInfo mod;
        public final AnalysisResult.Dependency dependency;
        public final boolean optional;

        private Dependent(AnalysisResult.ModInfo mod, AnalysisResult.Dependency dependency,
                          boolean optional) {
            this.mod = mod;
            this.dependency = dependency;
            this.optional = optional;
        }
    }

    public static final class Node {
        public final AnalysisResult.ModInfo mod;
        public final boolean optional;
        public boolean reference;
        public boolean cycle;
        public final List<Node> children = new ArrayList<>();

        private Node(AnalysisResult.ModInfo mod, boolean optional) {
            this.mod = mod;
            this.optional = optional;
        }
    }
}
