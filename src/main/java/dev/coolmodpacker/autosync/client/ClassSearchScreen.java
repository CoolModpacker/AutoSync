package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.ClassSearch;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only search of class and package names inside installed mod jars.
 * Accepts dots or slashes, for example com.example.Mod or com/example.
 */
public class ClassSearchScreen extends BaseScreen {

    private final Screen parent;
    private final AnalysisResult result;
    private EditBox queryBox;
    private String query = "";
    private ClassSearch.Result found;
    private final List<ClassSearch.Match> entries = new ArrayList<>();
    private volatile String status = "Введите класс или пакет и нажмите «Найти»";
    private volatile boolean busy;
    private volatile Thread searcher;
    private int generation;
    private int page;

    public ClassSearchScreen(Screen parent, AnalysisResult result) {
        super(UiText.literal("Поиск класса"));
        this.parent = parent;
        this.result = result;
    }

    @Override
    protected void init() {
        int gap = 4;
        int total = Math.min(430, this.width - 30);
        int left = this.width / 2 - total / 2;
        int buttonWidth = Math.min(90, total / 4);
        this.queryBox = new EditBox(this.font, left, 30, total - buttonWidth - gap, 20,
            UiText.literal("Класс или пакет"));
        this.queryBox.setMaxLength(180);
        this.queryBox.setValue(this.query);
        EditBoxes.hint(this.queryBox, UiText.literal("Например com.example или com/example"));
        this.addRenderableWidget(this.queryBox);
        Button search = Buttons.builder(UiText.literal("Найти"), button -> search())
            .bounds(left + total - buttonWidth, 30, buttonWidth, 20).build();
        search.active = !this.busy;
        addRenderableWidget(search);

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
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - 70, this.height - 28, 140, 20).build());
    }

    private void search() {
        if (this.busy) {
            return;
        }
        if (this.queryBox != null) {
            this.query = this.queryBox.getValue().trim();
        }
        if (this.query.isEmpty()) {
            this.status = "Введите класс или пакет";
            this.rebuild();
            return;
        }
        this.busy = true;
        this.entries.clear();
        this.found = null;
        this.page = 0;
        this.status = "Поиск класса по jar...";
        int myGeneration = ++this.generation;
        String requested = this.query;
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            ClassSearch.Result result = null;
            String error = null;
            try {
                result = ClassSearch.search(gameDir, requested);
            } catch (Exception exception) {
                error = message(exception);
            }
            ClassSearch.Result finalResult = result;
            String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка: " + finalError;
                    } else {
                        this.found = finalResult;
                        this.entries.addAll(finalResult.matches);
                        this.status = "Найдено классов: " + finalResult.matches.size()
                            + " в " + finalResult.jars + " jar"
                            + (finalResult.truncated ? " • показаны первые 300" : "")
                            + (finalResult.errors > 0 ? " • ошибок чтения: " + finalResult.errors : "");
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-class-search");
        thread.setDaemon(true);
        this.searcher = thread;
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "Поиск класса по jar", this.width / 2, 14, 0xFFFFFF);
        int maxChars = Math.max(30, this.width / 6 - 4);
        int color = this.status != null && this.status.startsWith("Ошибка")
            ? 0xFFFF7777 : 0xFFAAAAAA;
        graphics.centeredText(this.font, UiText.shortText(this.status, maxChars),
            this.width / 2, 56, color);
        if (this.busy) {
            return;
        }
        int pageSize = pageSize();
        int from = this.page * pageSize;
        int to = Math.min(this.entries.size(), from + pageSize);
        int y = 74;
        for (int i = from; i < to; i++) {
            ClassSearch.Match match = this.entries.get(i);
            String mod = modName(match.file);
            String line = match.className + (mod == null ? "" : " | " + mod)
                + " | " + match.file;
            graphics.text(this.font, UiText.shortText(line, maxChars), 20, y,
                0xFFDDDDDD, false);
            y += 11;
        }
        if (this.entries.isEmpty()) {
            graphics.centeredText(this.font,
                UiText.shortText("Совпадений нет или поиск ещё не запускался", maxChars),
                this.width / 2, 90, 0xFF777777);
        }
        int pages = pages();
        if (pages > 1) {
            graphics.centeredText(this.font, "Страница " + (this.page + 1) + " из " + pages,
                this.width / 2, this.height - 66, 0xFFAAAAAA);
        }
    }

    private int pageSize() {
        return Math.max(4, (this.height - 150) / 11);
    }

    private int pages() {
        return Math.max(1, (this.entries.size() + pageSize() - 1) / pageSize());
    }

    private String modName(String file) {
        if (this.result == null || file == null) {
            return null;
        }
        for (AnalysisResult.ModInfo mod : this.result.mods) {
            if (mod.file != null && mod.file.equalsIgnoreCase(file)) {
                if (mod.name != null && !mod.name.trim().isEmpty()) {
                    return mod.name;
                }
                if (mod.modId != null && !mod.modId.trim().isEmpty()) {
                    return mod.modId;
                }
            }
        }
        return null;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    @Override
    public void onClose() {
        this.generation++;
        Thread thread = this.searcher;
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
