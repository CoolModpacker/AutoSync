package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ModpackExporter;
import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.export.ExportFormat;
import dev.coolmodpacker.autosync.core.publish.SafePublication;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Exports the build in four formats: a friend ZIP with the whole pack
 * folder, Modrinth .mrpack, CurseForge .zip and MCBBS .zip. A safe
 * publication is downloaded and exported in all four formats. Export never
 * changes source files, keys or tokens.
 */
public class ModpackExportScreen extends BaseScreen {

    private static final int START_Y = 34;
    private static final int ROW_HEIGHT = 27;
    private static final int BOX_HEIGHT = 18;

    private static final class FieldLabel {
        final String text;
        final int x;
        final int y;
        final int width;

        FieldLabel(String text, int x, int y, int width) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.width = width;
        }
    }

    private final Screen parent;
    private final State state;
    private final SafePublication safe;
    private final List<FieldLabel> labels = new ArrayList<>();
    private EditBox nameBox;
    private EditBox versionBox;
    private EditBox loaderBox;
    private String name = "AutoSync Pack";
    private String version = "1.0.0";
    private String loaderVersion = "";
    private final boolean[] selected = new boolean[] {true, true, true, true};
    private volatile String status;
    private volatile int statusColor = 0xFFAAAAAA;
    private volatile String progress = "";
    private boolean busy;
    private boolean started;

    public ModpackExportScreen(Screen parent, State state) {
        this(parent, state, null);
    }

    public ModpackExportScreen(Screen parent, State state, SafePublication safe) {
        super(UiText.literal("Экспорт сборки"));
        this.parent = parent;
        this.state = state;
        this.safe = safe;
        if (safe != null) {
            safe.normalize();
            this.name = safe.name;
            this.version = safe.version;
            this.loaderVersion = safe.loaderVersion;
        }
    }

    private boolean isSafe() {
        return this.safe != null;
    }

    @Override
    protected void init() {
        this.labels.clear();
        int margin = 10;
        int totalWidth = Math.max(180, Math.min(360, this.width - margin * 2));
        int x = this.width / 2 - totalWidth / 2;
        if (this.isSafe()) {
            String subtitle = "Все 4 формата • моды скачиваются из " + this.safe.loader
                + " " + this.safe.minecraftVersion;
            this.labels.add(new FieldLabel(subtitle, x, 26, totalWidth));
            String mods = "Модов в публикации: " + this.safe.modCount();
            this.labels.add(new FieldLabel(mods, x, 40, totalWidth));
        } else {
            this.nameBox = field(x, rowY(0), totalWidth, "Название сборки", this.name, 80);
            this.versionBox = field(x, rowY(1), totalWidth, "Версия сборки", this.version, 40);
            this.loaderBox = field(x, rowY(2), totalWidth, "Версия загрузчика (необязательно)",
                this.loaderVersion, 40);
            EditBoxes.hint(this.loaderBox, UiText.literal("Например, 21.1.200"));

            String formats = "Форматы (нажмите, чтобы выбрать):";
            this.labels.add(new FieldLabel(formats, x, rowY(3) - 8, totalWidth));
            int gap = 6;
            int colWidth = Math.max(80, (totalWidth - gap) / 2);
            int row = rowY(3) + 2;
            for (int i = 0; i < 4; i++) {
                ExportFormat format = ExportFormat.values()[i];
                final int index = i;
                int cx = x + (i % 2) * (colWidth + gap);
                int cy = row + (i / 2) * 22;
                String label = format.label();
                Checkbox box = Checkbox.builder(
                        UiText.literal(UiText.fit(this.font, label, colWidth - 24)),
                        this.font)
                    .pos(cx, cy)
                    .maxWidth(colWidth)
                    .selected(this.selected[i])
                    .onValueChange((checkbox, value) -> this.selected[index] = value)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(
                        UiText.literal(format.description())))
                    .build();
                this.addRenderableWidget(box);
            }
        }

        int bottom = this.height - 26;
        int gap = 4;
        int available = Math.max(120, this.width - 16);
        int backWidth = Math.min(110, Math.max(56, this.font.width("Назад") + 16));
        int exportWidth = Math.min(190, Math.max(110, this.font.width(
            this.isSafe() ? "Экспортировать 4 формата" : "Экспортировать") + 16));
        if (backWidth + gap + exportWidth > available) {
            exportWidth = Math.max(80, available - gap - backWidth);
        }
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", backWidth - 8)),
                button -> {
                    capture();
                    ScreenUtil.setScreen(this.parent);
                })
            .bounds(8, bottom, backWidth, 20).build());

        Button export = Buttons.builder(UiText.literal(fit(
                this.busy ? "Экспорт..." : this.isSafe()
                    ? "Экспортировать 4 формата" : "Экспортировать", exportWidth - 8)),
                button -> export())
            .tooltip(UiText.literal(this.isSafe()
                ? "Скачать моды, проверить хеши и собрать все 4 формата"
                : "Собрать выбранные форматы в autosync/exports"))
            .bounds(this.width - 8 - exportWidth, bottom, exportWidth, 20).build();
        export.active = !this.busy;
        addRenderableWidget(export);

        if (!this.isSafe()) {
            int allWidth = Math.min(140, Math.max(80, this.font.width("Все 4 формата") + 16));
            boolean sameRow = backWidth + gap + exportWidth + 6 + allWidth <= available;
            int allX;
            int allY;
            int allW = allWidth;
            if (sameRow) {
                allX = this.width - 8 - exportWidth - 6 - allWidth;
                allY = bottom;
            } else {
                allW = Math.min(allWidth, available);
                allX = this.width - 8 - allW;
                allY = bottom - 24;
            }
            Button all = Buttons.builder(UiText.literal(fit("Все 4 формата", allW - 8)),
                    button -> selectAll())
                .tooltip(UiText.literal("Отметить все четыре формата"))
                .bounds(allX, allY, allW, 20).build();
            all.active = !this.busy;
            addRenderableWidget(all);
        }
    }

    private int rowY(int row) {
        return START_Y + row * ROW_HEIGHT;
    }

    private EditBox field(int x, int y, int width, String label, String value, int maxLength) {
        this.labels.add(new FieldLabel(label, x, y - 9, width));
        EditBox box = new EditBox(this.font, x, y, width, BOX_HEIGHT, UiText.literal(label));
        box.setMaxLength(maxLength);
        if (value != null) {
            box.setValue(value);
        }
        this.addRenderableWidget(box);
        return box;
    }

    private void selectAll() {
        for (int i = 0; i < this.selected.length; i++) {
            this.selected[i] = true;
        }
        this.rebuild();
    }

    private void capture() {
        if (this.nameBox != null) {
            this.name = this.nameBox.getValue().trim();
        }
        if (this.versionBox != null) {
            this.version = this.versionBox.getValue().trim();
        }
        if (this.loaderBox != null) {
            this.loaderVersion = this.loaderBox.getValue().trim();
        }
    }

    private void export() {
        if (this.busy) {
            return;
        }
        capture();
        List<ExportFormat> formats = new ArrayList<>();
        if (this.isSafe()) {
            for (ExportFormat format : ExportFormat.values()) {
                formats.add(format);
            }
        } else {
            ExportFormat[] values = ExportFormat.values();
            for (int i = 0; i < values.length; i++) {
                if (this.selected[i]) {
                    formats.add(values[i]);
                }
            }
        }
        if (formats.isEmpty()) {
            this.status = "Выберите хотя бы один формат экспорта.";
            this.statusColor = 0xFF7777;
            this.rebuild();
            return;
        }
        this.busy = true;
        this.status = "Подготовка экспорта...";
        this.statusColor = 0xFFFF55;
        this.progress = "";
        this.rebuild();
        final List<ExportFormat> chosen = new ArrayList<>(formats);
        final String packName = this.name;
        final String packVersion = this.version;
        final String loaderVer = this.loaderVersion;
        final SafePublication publication = this.safe;
        PlatformHelper platform = PlatformHelper.getInstance();
        final Path gameDir = platform.getGameDir();
        final String loader = platform.getPlatformName();
        final String gameVersion = platform.getMinecraftVersion();
        Thread thread = new Thread(() -> {
            ModpackExporter.Result exported = null;
            String error = null;
            try {
                ProgressListener listener = (message, done, total) -> {
                    this.progress = message == null ? "" : message;
                };
                if (publication != null) {
                    exported = ModpackExporter.exportSafeAll(gameDir, publication, listener);
                } else {
                    exported = ModpackExporter.exportAll(gameDir, packName, packVersion, loaderVer,
                        chosen, loader, gameVersion, listener);
                }
            } catch (Exception exception) {
                error = message(exception);
            }
            final ModpackExporter.Result finalExported = exported;
            final String finalError = error;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    if (finalError != null) {
                        this.status = "Ошибка экспорта: " + finalError;
                        this.statusColor = 0xFF7777;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                        return;
                    }
                    if (finalExported == null) {
                        this.status = "Ошибка экспорта: архивы не созданы.";
                        this.statusColor = 0xFF7777;
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                        return;
                    }
                    ScreenUtil.setScreen(new ExportResultScreen(this, this.state,
                        finalExported, gameDir));
                });
            }
        }, "AutoSync-export");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font,
            fit(this.isSafe() ? "ЭКСПОРТ БЕЗОПАСНОЙ ПУБЛИКАЦИИ" : "ЭКСПОРТ СБОРКИ", maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        for (FieldLabel label : this.labels) {
            graphics.text(this.font, fit(label.text, label.width), label.x, label.y,
                0xFFCCCCCC, false);
        }

        int bottom = this.height - 54;
        int y = this.isSafe() ? 60 : 168;
        if (this.status != null) {
            for (String line : UiText.wrap(this.font, this.status, maxWidth)) {
                if (y + 10 > bottom) {
                    return;
                }
                graphics.centeredText(this.font, line, this.width / 2, y,
                    this.statusColor);
                y += 10;
            }
        }
        if (this.busy && this.progress != null && !this.progress.trim().isEmpty()) {
            if (y + 10 <= bottom) {
                graphics.centeredText(this.font, fit(this.progress, maxWidth),
                    this.width / 2, y, 0xFFAAAAAA);
                y += 10;
            }
            int barWidth = Math.min(240, Math.max(80, this.width - 60));
            int bx = this.width / 2 - barWidth / 2;
            if (y + 12 <= bottom) {
                graphics.fill(bx - 1, y - 1, bx + barWidth + 1, y + 9, 0xFF000000);
                graphics.fill(bx, y, bx + barWidth, y + 8, 0xFF444444);
                graphics.fill(bx, y, bx + Math.max(4, barWidth / 3), y + 8, 0xFF55FF55);
                y += 12;
            }
        }
        String hint = this.isSafe()
            ? "Архивы сохраняются в autosync/exports. Моды скачиваются, проверяются по SHA-1/SHA-512; исходные файлы не изменяются."
            : "Архивы сохраняются в autosync/exports. Ключи и токены не включаются; исходные файлы не изменяются.";
        int hintY = this.height - 42;
        for (String line : UiText.wrap(this.font, hint, maxWidth)) {
            if (hintY + 10 > this.height - 28) {
                return;
            }
            graphics.centeredText(this.font, line, this.width / 2, hintY, 0xFF888888);
            hintY += 10;
        }
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
    }

    @Override
    public void onClose() {
        capture();
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
