package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.CrashReport;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only crash report: the newest file from crash-reports, its header and
 * the installed mods whose jars contain classes from the stack trace.
 */
public class CrashReportScreen extends BaseScreen {

    private final Screen parent;
    private final AnalysisResult result;
    private CrashReport report;
    private volatile String status = "Чтение crash-reports...";
    private volatile boolean busy;
    private boolean started;
    private volatile Thread loader;
    private int page;

    public CrashReportScreen(Screen parent, AnalysisResult result) {
        super(UiText.literal("Краш-лог"));
        this.parent = parent;
        this.result = result;
    }

    @Override
    protected void init() {
        int gap = 4;
        int bottomWidth = Math.min(130, (this.width - 30 - gap * 2) / 3);
        int bottomLeft = this.width / 2 - (bottomWidth * 3 + gap * 2) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Поиск класса"), button ->
            ScreenUtil.setScreen(new ClassSearchScreen(this, this.result)))
            .bounds(bottomLeft, this.height - 28, bottomWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Обновить"), button -> {
            load();
            this.rebuild();
        }).bounds(bottomLeft + bottomWidth + gap, this.height - 28, bottomWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(bottomLeft + (bottomWidth + gap) * 2, this.height - 28, bottomWidth, 20)
            .build());

        int navY = this.height - 52;
        int navWidth = Math.min(120, (this.width - 30 - gap) / 2);
        int navLeft = this.width / 2 - navWidth - gap / 2;
        Button previous = Buttons.builder(UiText.literal("Раньше"), button -> {
            if (this.page > 0) {
                this.page--;
                this.rebuild();
            }
        }).bounds(navLeft, navY, navWidth, 20).build();
        previous.active = this.page > 0;
        addRenderableWidget(previous);
        Button next = Buttons.builder(UiText.literal("Ещё"), button -> {
            if (this.page + 1 < pages()) {
                this.page++;
                this.rebuild();
            }
        }).bounds(navLeft + navWidth + gap, navY, navWidth, 20).build();
        next.active = this.page + 1 < pages();
        addRenderableWidget(next);

        if (!this.started && !this.busy) {
            this.started = true;
            load();
        }
    }

    private void load() {
        if (this.busy) {
            return;
        }
        this.started = true;
        this.busy = true;
        this.report = null;
        this.status = "Чтение crash-reports...";
        this.page = 0;
        final Path gameDir = PlatformHelper.getInstance().getGameDir();
        final AnalysisResult analysis = this.result;
        Thread thread = new Thread(() -> {
            CrashReport loaded = null;
            String error = null;
            try {
                loaded = CrashReport.loadLatest(gameDir, analysis);
            } catch (Exception exception) {
                error = message(exception);
            }
            CrashReport finalLoaded = loaded;
            String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка: " + finalError;
                    } else {
                        this.report = finalLoaded;
                        this.status = finalLoaded.suspects.isEmpty()
                            ? "Подозреваемых модов не найдено"
                            : "Подозреваемых модов: " + finalLoaded.suspects.size();
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-crash-report");
        thread.setDaemon(true);
        this.loader = thread;
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Последний краш-лог", this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(30, this.width / 6 - 4);
        if (this.busy) {
            graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
                this.width / 2, 40, 0xFFAAAAAA);
            return;
        }
        int color = this.status != null && this.status.startsWith("Ошибка")
            ? 0xFFFF7777 : 0xFFAAAAAA;
        graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
            this.width / 2, 34, color);
        List<String> lines = lines();
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(lines.size(), from + pageSize);
        int y = 54;
        for (int i = from; i < to; i++) {
            String line = lines.get(i);
            graphics.text(this.font, UiText.shortText(line, maxChars), 20, y,
                lineColor(line), false);
            y += 11;
        }
        if (lines.isEmpty() && this.report == null) {
            graphics.centeredText(this.font, "Краш-лог не загружен", this.width / 2, 80,
                0xFF777777);
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 66, 0xFFAAAAAA);
        }
    }

    private List<String> lines() {
        List<String> lines = new ArrayList<>();
        if (this.report == null) {
            return lines;
        }
        lines.add("Файл: " + text(this.report.file));
        lines.add("Время: " + text(this.report.time));
        lines.add("Описание: " + text(this.report.description));
        lines.add("Minecraft: " + text(this.report.minecraftVersion));
        lines.add("Подозреваемые моды: " + this.report.suspects.size());
        for (CrashReport.Suspect suspect : this.report.suspects) {
            lines.add("  - " + displayName(suspect) + " [" + text(suspect.modId) + "] | "
                + text(suspect.version));
            lines.add("      файл: " + text(suspect.file)
                + " | классов: " + suspect.classes.size());
            int shown = 0;
            for (String className : suspect.classes) {
                if (shown >= 4) {
                    lines.add("      и ещё " + (suspect.classes.size() - shown) + " классов");
                    break;
                }
                lines.add("      " + className);
                shown++;
            }
        }
        if (!this.report.stack.isEmpty()) {
            lines.add("");
            lines.add("Строки стека с классами модов:");
            for (String line : this.report.stack) {
                lines.add("  " + line);
            }
        } else if (!this.report.suspects.isEmpty()) {
            lines.add("");
            lines.add("Строки стека скрыты: совпадения уже перечислены выше.");
        } else {
            lines.add("");
            lines.add("Совпадений классов с установленными jar не найдено.");
            lines.add("Проверьте crash-reports вручную или уточните моды.");
        }
        return lines;
    }

    private static String displayName(CrashReport.Suspect suspect) {
        if (suspect.name != null && !suspect.name.trim().isEmpty()) {
            return suspect.name;
        }
        if (suspect.modId != null && !suspect.modId.trim().isEmpty()) {
            return suspect.modId;
        }
        return suspect.file == null ? "мод" : suspect.file;
    }

    private int lineColor(String line) {
        if (line.startsWith("  - ")) {
            return 0xFFFFCC77;
        }
        if (line.contains("Совпадений классов") || line.startsWith("      и ещё")) {
            return 0xFFAAAAAA;
        }
        if (line.startsWith("Описание:") || line.startsWith("Подозреваемые")
            || line.startsWith("Строки стека")) {
            return 0xFFFFDD88;
        }
        return 0xFFDDDDDD;
    }

    private int pageSize() {
        return Math.max(4, (this.height - 126) / 11);
    }

    private int pages() {
        return Math.max(1, (lines().size() + pageSize() - 1) / pageSize());
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    @Override
    public void onClose() {
        Thread thread = this.loader;
        if (thread != null) {
            thread.interrupt();
        }
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
