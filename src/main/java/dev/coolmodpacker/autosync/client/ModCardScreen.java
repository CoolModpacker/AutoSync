package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.DependencyTree;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Read-only card for one installed mod: metadata, installed dependencies,
 * reverse dependencies, missing files and the update state.
 */
public class ModCardScreen extends BaseScreen {

    private final Screen parent;
    private final AnalysisResult result;
    private final DependencyTree tree;
    private final AnalysisResult.ModInfo mod;
    private final DependencyTreeScreen treeScreen;
    private int page;

    public ModCardScreen(Screen parent, AnalysisResult result, DependencyTree tree,
                         AnalysisResult.ModInfo mod) {
        this(parent, result, tree, mod, null);
    }

    public ModCardScreen(Screen parent, AnalysisResult result, DependencyTree tree,
                         AnalysisResult.ModInfo mod, DependencyTreeScreen treeScreen) {
        super(UiText.literal("Карточка мода"));
        this.parent = parent;
        this.result = result;
        this.tree = tree;
        this.mod = mod;
        this.treeScreen = treeScreen;
    }

    @Override
    protected void init() {
        int bottom = this.height - 28;
        int width = Math.min(120, (this.width - 40) / 2);
        int left = this.width / 2 - width - 2;
        int pages = pages();
        Button previous = Buttons.builder(UiText.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(left, bottom, width, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(UiText.literal("Ещё"), button -> {
            if (this.page + 1 < pages) {
                this.page++;
                this.rebuild();
            }
        }).bounds(left + width + 4, bottom, width, 20).build();
        next.active = this.page + 1 < pages;
        addRenderableWidget(next);
        int gap = 4;
        int actionW = Math.min(140, (this.width - 40 - gap) / 2);
        int actionLeft = this.width / 2 - actionW - gap / 2;
        addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Назад", actionW - 8)), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(actionLeft, bottom - 24, actionW, 20).build());
        addRenderableWidget(Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Показать в дереве", actionW - 8)),
                button -> showInTree())
            .bounds(actionLeft + actionW + gap, bottom - 24, actionW, 20).build());
    }

    private void showInTree() {
        DependencyTreeScreen target = this.treeScreen;
        if (target == null) {
            target = new DependencyTreeScreen(this.parent, this.result);
        }
        ScreenUtil.setScreen(target);
        target.focusMod(this.mod);
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Карточка мода", this.width / 2, 12, 0xFFFFFF);
        graphics.centeredText(this.font, UiText.shortText(
                DependencyTree.displayName(this.mod), Math.max(20, this.width / 6 - 4)),
            this.width / 2, 26, 0xFFDDDDDD);
        List<String> lines = lines();
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(lines.size(), from + pageSize);
        int y = 46;
        for (int i = from; i < to; i++) {
            graphics.text(this.font, UiText.shortText(lines.get(i), maxChars()), 20, y,
                color(lines.get(i)), false);
            y += 11;
        }
        if (lines.isEmpty()) {
            graphics.centeredText(this.font, "Нет данных", this.width / 2, 60, 0xFFAAAAAA);
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 66, 0xFFAAAAAA);
        }
    }

    private List<String> lines() {
        List<String> lines = new ArrayList<>();
        lines.add("ID: " + text(this.mod.modId));
        lines.add("Версия: " + text(this.mod.version));
        lines.add("Загрузчик: " + text(this.mod.loader));
        lines.add("Сторона: " + text(this.mod.side));
        lines.add("Файл: " + text(this.mod.file));
        lines.add("Размер: " + bytes(this.mod.size == null ? 0L : this.mod.size));
        lines.add("Классы: " + this.mod.classes + " | assets: " + this.mod.assets
            + " | data: " + this.mod.data + " | mixin: " + this.mod.mixins);
        if (this.mod.error != null) {
            lines.add("Ошибка: " + this.mod.error);
        }
        if (this.mod.sha512 != null && this.mod.sha512.length() >= 128) {
            lines.add("SHA-512:");
            lines.add("  " + this.mod.sha512.substring(0, 64));
            lines.add("  " + this.mod.sha512.substring(64, 128));
        } else {
            lines.add("SHA-512: " + text(this.mod.sha512));
        }

        lines.add("Зависимости:");
        if (this.mod.dependencies.isEmpty()) {
            lines.add("  нет");
        } else {
            for (AnalysisResult.Dependency dependency : this.mod.dependencies) {
                lines.add("  - " + dependencyText(dependency));
            }
        }

        lines.add("Кто зависит:");
        List<DependencyTree.Dependent> dependents = this.tree.dependentsOf(this.mod.modId);
        if (dependents.isEmpty()) {
            lines.add("  никто из установленных модов");
        } else {
            for (DependencyTree.Dependent dependent : dependents) {
                lines.add("  - " + DependencyTree.displayName(dependent.mod)
                    + " [" + text(dependent.mod.modId) + "]"
                    + (dependent.optional ? " | опционально" : " | обязательно"));
            }
        }

        if (!this.mod.breaks.isEmpty()) {
            lines.add("Несовместимости:");
            for (AnalysisResult.Dependency conflict : this.mod.breaks) {
                lines.add("  - " + dependencyText(conflict));
            }
        }

        List<String> missing = new ArrayList<>();
        for (AnalysisResult.MissingDependency entry : this.result.missingDependencies) {
            if (same(entry.file, this.mod.file) || same(entry.modId, this.mod.modId)) {
                missing.add(entry.modId
                    + (entry.versionRange == null ? "" : " " + entry.versionRange)
                    + (entry.requiredBy == null ? "" : " | нужно: " + entry.requiredBy));
            }
        }
        if (!missing.isEmpty()) {
            lines.add("Не найдено:");
            for (String entry : missing) {
                lines.add("  - " + entry);
            }
        }

        AnalysisResult.UpdateInfo update = update();
        if (update == null) {
            lines.add("Обновление: не проверялось или не найдено");
        } else if (update.error != null) {
            lines.add("Обновление: ошибка " + update.error);
        } else {
            lines.add("Обновление: " + text(update.currentVersion) + " -> "
                + text(update.latestVersion) + " | " + text(update.fileName));
        }

        List<String> problems = new ArrayList<>();
        for (AnalysisResult.Issue issue : this.result.issues) {
            if (same(issue.file, this.mod.file)) {
                problems.add("[" + issue.severity + "] " + issue.message);
            }
        }
        if (!problems.isEmpty()) {
            lines.add("Проблемы:");
            for (String problem : problems) {
                lines.add("  - " + problem);
            }
        }
        return lines;
    }

    private AnalysisResult.UpdateInfo update() {
        for (AnalysisResult.UpdateInfo update : this.result.updates) {
            if (same(update.modId, this.mod.modId)
                || same(update.localFile, this.mod.file)) {
                return update;
            }
        }
        return null;
    }

    private static String dependencyText(AnalysisResult.Dependency dependency) {
        if (dependency == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        text.append(text(dependency.modId));
        if (dependency.versionRange != null && !dependency.versionRange.trim().isEmpty()) {
            text.append(' ').append(dependency.versionRange.trim());
        }
        if (DependencyTree.isOptional(dependency)) {
            text.append(" | опционально");
        } else if ("incompatible".equalsIgnoreCase(dependency.type)) {
            text.append(" | несовместимо");
        } else {
            text.append(" | обязательно");
        }
        if (dependency.side != null && !dependency.side.trim().isEmpty()
            && !"BOTH".equalsIgnoreCase(dependency.side)) {
            text.append(" | ").append(dependency.side);
        }
        return text.toString();
    }

    private int color(String line) {
        if (line.startsWith("Ошибка") || line.startsWith("  - [error]")) {
            return 0xFFFF7777;
        }
        if (line.startsWith("Не найдено") || line.startsWith("Проблемы")) {
            return 0xFFFFCC77;
        }
        if (line.startsWith("Зависимости") || line.startsWith("Кто зависит")
            || line.startsWith("Несовместимости") || line.startsWith("Обновление")
            || line.startsWith("SHA-512")) {
            return 0xFFFFDD88;
        }
        return 0xFFDDDDDD;
    }

    private int pageSize() {
        return Math.max(4, (this.height - 120) / 11);
    }

    private int pages() {
        return Math.max(1, (lines().size() + pageSize() - 1) / pageSize());
    }

    private int maxChars() {
        return Math.max(30, this.width / 6 - 4);
    }

    private static boolean same(String first, String second) {
        return first != null && second != null && first.equalsIgnoreCase(second);
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    private static String bytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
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
