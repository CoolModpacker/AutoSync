package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.core.CheckResult;
import dev.coolmodpacker.autosync.core.PackUpdate;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.SelfUpdate;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.StateStore;
import dev.coolmodpacker.autosync.core.UpdateEngine;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;

public class AutoSyncScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final List<Line> lines = new ArrayList<>();
    private CheckResult result;
    private boolean checking;
    private boolean checked;
    private int generation;
    private String localError;
    private boolean selfPromptOffered;
    private boolean packPromptOffered;
    private boolean flowScheduled;

    public AutoSyncScreen(Screen parent, State state) {
        super(UiText.literal("AutoSync"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        this.lines.clear();
        if (this.result != null && this.result.selfStatus == CheckResult.Status.UPDATE_AVAILABLE
            && this.result.selfUpdate != null
            && this.state.isIgnored("mod", this.result.selfUpdate.version)) {
            this.result = null;
            this.checked = false;
            this.checking = false;
        }
        if (!this.checked && !this.checking) {
            startCheck();
        }
        buildContent();
        buildBottomButtons();
        if (this.result != null && !this.checking) {
            scheduleUpdateFlow();
        }
    }

    private void buildContent() {
        int y = 46;
        if (this.checking || this.result == null) {
            addLine("Проверка обновлений...", y, 0xAAAAAA);
            return;
        }
        CheckResult check = this.result;
        boolean hasUpdate = check.selfStatus == CheckResult.Status.UPDATE_AVAILABLE
            || check.packStatus == CheckResult.Status.UPDATE_AVAILABLE;
        boolean hasError = check.selfStatus == CheckResult.Status.ERROR
            || check.packStatus == CheckResult.Status.ERROR;
        boolean blocked = check.packStatus == CheckResult.Status.BLOCKED;
        if (!hasUpdate && !hasError && !blocked) {
            addLine("Обновлений нет", y, 0x55FF55);
            y += 22;
        } else if (!hasUpdate && hasError) {
            addLine("Не удалось проверить обновления", y, 0xFF5555);
            y += 22;
        }
        CheckResult.Status self = check.selfStatus;
        switch (self) {
            case UPDATE_AVAILABLE: {
                SelfUpdate update = check.selfUpdate;
                addLine("AutoSync: " + text(check.currentModVersion) + " → " + text(update.version), y, 0xFFFF55);
                addUpdateButtons(y + 17, this::openSelfConfirm, this::ignoreSelf);
                y += 43;
                break;
            }
            case UP_TO_DATE: {
                addLine("AutoSync " + text(check.currentModVersion) + ": последняя версия", y, 0x55FF55);
                y += 23;
                break;
            }
            case IGNORED: {
                addLine("AutoSync: эта версия пропущена", y, 0xAAAAAA);
                y += 23;
                break;
            }
            case NO_VARIANT: {
                addLine("AutoSync: нет сборки для этой версии игры", y, 0xAAAAAA);
                y += 23;
                break;
            }
            case ERROR: {
                addLine("AutoSync: ошибка проверки", y, 0xFF5555);
                y += 23;
                break;
            }
            default: {
                addLine("AutoSync: проверка...", y, 0xAAAAAA);
                y += 23;
                break;
            }
        }

        CheckResult.Status pack = check.packStatus;
        switch (pack) {
            case NO_SELECTED_PACK:
                addLine("Сборка не выбрана", y, 0xFFFF55);
                break;
            case UPDATE_AVAILABLE: {
                PackUpdate update = check.packUpdate;
                String name = update.info.displayName();
                String from = text(check.currentPackVersion);
                String to = update.variant == null ? "" : text(update.variant.version);
                addLine("Сборка " + name + ": " + from + " → " + to, y, 0xFFFF55);
                addUpdateButtons(y + 17, this::openPackConfirm, this::ignorePack);
                y += 43;
                break;
            }
            case UP_TO_DATE: {
                addLine("Сборка " + text(check.selectedPackName) + " " + text(check.currentPackVersion)
                    + ": последняя версия", y, 0x55FF55);
                y += 23;
                break;
            }
            case IGNORED: {
                addLine("Сборка: эта версия пропущена", y, 0xAAAAAA);
                y += 23;
                break;
            }
            case NO_VARIANT: {
                addLine("Для этой версии игры нет варианта сборки", y, 0xFF5555);
                y += 23;
                break;
            }
            case BLOCKED: {
                addLine("Сначала обновите AutoSync", y, 0xFFFF55);
                y += 23;
                break;
            }
            case ERROR: {
                addLine("Сборка: ошибка проверки", y, 0xFF5555);
                y += 23;
                break;
            }
            default: {
                addLine("Сборка: проверка...", y, 0xAAAAAA);
                y += 23;
                break;
            }
        }

        if (this.localError != null && !this.localError.trim().isEmpty()) {
            for (String line : UiText.wrap(this.localError, 52)) {
                if (y > this.height - 75) {
                    break;
                }
                addLine(line, y, 0xFF5555);
                y += 10;
            }
        }
        int shown = 0;
        for (String error : check.errors) {
            if (shown >= 2 || y > this.height - 75) {
                break;
            }
            for (String line : UiText.wrap(error, 52)) {
                if (y > this.height - 75) {
                    break;
                }
                addLine(line, y, 0xFF7777);
                y += 10;
            }
            shown++;
        }
    }

    private void buildBottomButtons() {
        int bottom = this.height - 28;
        int gap = 4;
        int width = Math.min(150, (this.width - 30 - gap * 3) / 4);
        int total = width * 4 + gap * 3;
        int left = this.width / 2 - total / 2;
        int second = left + width + gap;
        int third = second + width + gap;
        int fourth = third + width + gap;
        int row1 = bottom - 24;

        addRenderableWidget(Buttons.builder(UiText.literal("Обновить"), button ->
            ScreenUtil.setScreen(new ModUpdatesScreen(this, this.state)))
            .tooltip(UiText.literal("Обновления установленных модов"))
            .bounds(left, row1, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Зависимости"), button ->
            ScreenUtil.setScreen(new DependenciesScreen(this, this.state)))
            .tooltip(UiText.literal("Найти и установить недостающие зависимости"))
            .bounds(second, row1, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Список"), button ->
            ScreenUtil.setScreen(new ModListScreen(this, this.state)))
            .tooltip(UiText.literal("Список файлов mods"))
            .bounds(third, row1, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Проверить"), button -> {
            this.checked = false;
            this.checking = false;
            this.result = null;
            this.localError = null;
            this.selfPromptOffered = false;
            this.packPromptOffered = false;
            this.rebuild();
        }).tooltip(UiText.literal("Проверить обновления AutoSync и сборки"))
            .bounds(fourth, row1, width, 20).build());

        int bottomWidth = Math.min(190, (this.width - 30 - gap * 2) / 3);
        int bottomTotal = bottomWidth * 3 + gap * 2;
        int bottomLeft = this.width / 2 - bottomTotal / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(bottomLeft, bottom, bottomWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(this.state.selectedPack == null
            ? "Установить сборку" : "Сменить сборку"), button ->
            ScreenUtil.setScreen(new PackSelectScreen(this, this.state)))
            .bounds(bottomLeft + bottomWidth + gap, bottom,
                bottomWidth * 2 + gap, 20).build());
    }

    private void addUpdateButtons(int y, Runnable onUpdate, Runnable onIgnore) {
        int gap = 4;
        int width = Math.min(150, (this.width - 30) / 2);
        int total = width * 2 + gap;
        int left = this.width / 2 - total / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Обновить"), button -> onUpdate.run())
            .bounds(left, y, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Игнорировать"), button -> onIgnore.run())
            .bounds(left + width + gap, y, width, 20).build());
    }

    private void startCheck() {
        this.checking = true;
        this.checked = true;
        this.localError = null;
        int myGeneration = ++this.generation;
        PlatformHelper platform = PlatformHelper.getInstance();
        Thread thread = new Thread(() -> {
            CheckResult check;
            try {
                check = PackService.check(platform, this.state);
            } catch (Exception exception) {
                check = new CheckResult();
                check.currentModVersion = platform.getModVersion();
                check.selfStatus = CheckResult.Status.ERROR;
                check.packStatus = CheckResult.Status.ERROR;
                check.errors.add(exception.getMessage() == null ? exception.getClass().getSimpleName()
                    : exception.getMessage());
                Constants.LOGGER.warn("Ошибка проверки AutoSync", exception);
            }
            CheckResult finalCheck = check;
            net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    if (myGeneration != this.generation) {
                        return;
                    }
                    this.result = finalCheck;
                    this.checking = false;
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                        this.scheduleUpdateFlow();
                    }
                });
            }
        }, "AutoSync-check");
        thread.setDaemon(true);
        thread.start();
    }

    private void scheduleUpdateFlow() {
        if (this.flowScheduled) {
            return;
        }
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        this.flowScheduled = true;
        minecraft.execute(() -> {
            this.flowScheduled = false;
            if (ScreenUtil.currentScreen() == this) {
                this.continueUpdateFlow();
            }
        });
    }

    private void continueUpdateFlow() {
        if (this.result == null || this.checking) {
            return;
        }
        CheckResult check = this.result;
        if (!this.selfPromptOffered
            && check.selfStatus == CheckResult.Status.UPDATE_AVAILABLE
            && check.selfUpdate != null) {
            this.openSelfConfirm();
            return;
        }
        if (!this.packPromptOffered
            && check.packStatus == CheckResult.Status.UPDATE_AVAILABLE
            && check.packUpdate != null) {
            this.openPackConfirm();
        }
    }

    private void openSelfConfirm() {
        if (this.result == null || this.result.selfUpdate == null) {
            return;
        }
        this.selfPromptOffered = true;
        ScreenUtil.setScreen(new SelfUpdatePromptScreen(this, this.state,
            this.result.currentModVersion, this.result.selfUpdate));
    }

    private void startSelfUpdate() {
        if (this.result == null || this.result.selfUpdate == null) {
            return;
        }
        AutoSyncClient.clearPendingSelfUpdate();
        SelfUpdate update = this.result.selfUpdate;
        PlatformHelper platform = PlatformHelper.getInstance();
        ScreenUtil.setScreen(new ProgressScreen(this, this.state, "Обновление AutoSync", listener ->
            UpdateEngine.applySelf(platform, update, listener)));
    }

    private void openPackConfirm() {
        if (this.result == null || this.result.packUpdate == null) {
            return;
        }
        this.packPromptOffered = true;
        PackUpdate update = this.result.packUpdate;
        PackUpdate captured = update;
        List<String> text = new ArrayList<>();
        text.add("Сборка: " + update.info.displayName());
        text.add("Было: " + text(this.result.currentPackVersion));
        text.add("Станет: " + text(update.variant == null ? update.manifest.version : update.variant.version));
        text.add("Файлов в сборке: " + update.manifest.files.size());
        text.add("Перед заменой старые файлы будут сохранены в autosync/backups.");
        ScreenUtil.setScreen(new ConfirmScreen(this,
            "Обновление сборки", text, "Обновить", "Игнорировать",
            () -> startPackUpdate(captured), this::ignorePackFromPrompt));
    }

    private void startPackUpdate(PackUpdate update) {
        PlatformHelper platform = PlatformHelper.getInstance();
        ScreenUtil.setScreen(new ProgressScreen(this, this.state, "Обновление сборки", listener ->
            UpdateEngine.applyPack(platform, this.state, update, listener)));
    }

    private void ignoreSelf() {
        if (this.result == null || this.result.selfUpdate == null) {
            return;
        }
        this.state.ignore("mod", this.result.selfUpdate.version);
        if (!saveState()) {
            return;
        }
        AutoSyncClient.clearPendingSelfUpdate();
        recheck();
    }

    private boolean ignorePackVersion() {
        if (this.result == null || this.result.packUpdate == null) {
            return false;
        }
        this.state.ignore("pack:" + this.result.packUpdate.info.id, this.result.packUpdate.variant.version);
        return saveState();
    }

    private void ignorePack() {
        if (ignorePackVersion()) {
            recheck();
        }
    }

    private void ignorePackFromPrompt() {
        if (ignorePackVersion()) {
            this.result = null;
            this.checked = false;
            this.checking = false;
            ScreenUtil.setScreen(this);
        }
    }

    private boolean saveState() {
        try {
            StateStore.save(PlatformHelper.getInstance().getGameDir(), this.state);
            return true;
        } catch (IOException exception) {
            this.localError = "Не удалось сохранить состояние: " + exception.getMessage();
            ScreenUtil.setScreen(new MessageScreen(this, "Ошибка",
                Arrays.asList("Не удалось сохранить состояние AutoSync", text(exception.getMessage())), "Назад"));
            return false;
        }
    }

    private void recheck() {
        this.result = null;
        this.checked = false;
        this.checking = false;
        this.rebuild();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "AutoSync", this.width / 2, 18, 0xFFFFFF);
        for (Line line : this.lines) {
            if (line.centered) {
                graphics.centeredText(this.font, line.text, this.width / 2, line.y, line.color);
            } else {
                graphics.text(this.font, line.text, 20, line.y, line.color, false);
            }
        }
    }

    @Override
    public void onClose() {
        this.generation++;
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void addLine(String text, int y, int color) {
        this.lines.add(new Line(text, y, color, true));
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(java.util.Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    private static final class Line {
        private final String text;
        private final int y;
        private final int color;
        private final boolean centered;

        private Line(String text, int y, int color, boolean centered) {
            this.text = text;
            this.y = y;
            this.color = color;
            this.centered = centered;
        }
    }
}
