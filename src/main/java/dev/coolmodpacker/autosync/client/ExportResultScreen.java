package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.FolderOpener;
import dev.coolmodpacker.autosync.core.ModpackExporter;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.export.ExportFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Result of an archive export. Shows all written files and lets the player
 * open the exports folder or copy its path when the system opener fails.
 */
public class ExportResultScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final ModpackExporter.Result result;
    private final Path gameDir;
    private Path folder;
    private String status = "Архивы готовы. Исходные файлы сборки не изменялись.";
    private int statusColor = 0xFFAAAAAA;
    private final List<String> details = new ArrayList<>();
    private boolean detailsButtonVisible;
    private int listBottom;

    public ExportResultScreen(Screen parent, State state, ModpackExporter.Result result, Path gameDir) {
        super(UiText.literal("Экспорт готов"));
        this.parent = parent;
        this.state = state;
        this.result = result;
        this.gameDir = gameDir;
    }

    @Override
    protected void init() {
        this.details.clear();
        if (this.result != null) {
            Path root = this.gameDir == null ? null : this.gameDir.toAbsolutePath().normalize();
            for (Map.Entry<ExportFormat, Path> entry : this.result.files.entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                Path file = entry.getValue().toAbsolutePath().normalize();
                if (this.folder == null && file.getParent() != null) {
                    this.folder = file.getParent();
                }
                String relative = root != null && file.startsWith(root)
                    ? root.relativize(file).toString() : file.getFileName().toString();
                this.details.add((entry.getKey() == null ? "Архив" : entry.getKey().label())
                    + ": " + relative.replace('\\', '/'));
            }
            for (String warning : this.result.warnings) {
                this.details.add("Предупреждение: " + warning);
            }
            for (String unresolved : this.result.unresolved) {
                this.details.add("Не разрешён на Modrinth/CurseForge: " + unresolved);
            }
        }
        if (this.folder == null) {
            this.folder = this.gameDir == null ? null
                : this.gameDir.toAbsolutePath().normalize().resolve("autosync").resolve("exports");
        }

        int bottom = this.height - 26;
        int gap = 4;
        int backWidth = Math.min(110, Math.max(56, this.font.width("Назад") + 16));
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, bottom, backWidth, 20).build());

        int rightSpace = Math.max(150, this.width - 16 - backWidth - 8);
        int buttonWidth = Math.max(64, (rightSpace - gap) / 2);
        int copyX = this.width - 8 - (buttonWidth * 2 + gap);
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Скопировать путь", buttonWidth - 8)),
                button -> copyPath())
            .tooltip(UiText.literal("Скопировать путь к папке экспорта в буфер обмена"))
            .bounds(copyX, bottom, buttonWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal(fit("Открыть папку", buttonWidth - 8)),
                button -> openFolder())
            .tooltip(UiText.literal("Открыть папку экспорта в проводнике или файловом менеджере"))
            .bounds(copyX + buttonWidth + gap, bottom, buttonWidth, 20).build());

        this.detailsButtonVisible = this.details.size() > 6;
        if (this.detailsButtonVisible) {
            addRenderableWidget(Buttons.builder(UiText.literal("Все подробности"),
                    button -> ScreenUtil.setScreen(new PagedTextScreen(this,
                        "Подробности экспорта", this.details)))
                .bounds(8, this.height - 76, Math.min(150,
                    Math.max(90, this.font.width("Все подробности") + 16)), 18).build());
            this.listBottom = this.height - 80;
        } else {
            this.listBottom = this.height - 58;
        }
    }

    private void copyPath() {
        if (this.folder == null) {
            this.status = "Путь экспорта неизвестен.";
            this.statusColor = 0xFF7777;
            this.rebuild();
            return;
        }
        String text = this.folder.toAbsolutePath().normalize().toString();
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null || minecraft.keyboardHandler == null) {
                throw new IllegalStateException("Буфер обмена недоступен");
            }
            minecraft.keyboardHandler.setClipboard(text);
            this.status = "Путь скопирован: " + text;
            this.statusColor = 0x55FF55;
        } catch (Exception exception) {
            this.status = "Не удалось скопировать путь: " + message(exception)
                + ". Путь: " + text;
            this.statusColor = 0xFF7777;
        }
        this.rebuild();
    }

    private void openFolder() {
        if (this.folder == null) {
            this.status = "Папка экспорта не найдена.";
            this.statusColor = 0xFF7777;
            this.rebuild();
            return;
        }
        try {
            FolderOpener.open(this.folder);
            this.status = "Открыта папка: " + this.folder.toAbsolutePath();
            this.statusColor = 0x55FF55;
        } catch (Exception exception) {
            this.status = "Не удалось открыть папку: " + message(exception)
                + " Нажмите «Скопировать путь» и откройте папку вручную: "
                + this.folder.toAbsolutePath();
            this.statusColor = 0xFF7777;
        }
        this.rebuild();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, fit("ЭКСПОРТ ГОТОВ", maxWidth),
            this.width / 2, 12, 0xFFFFFF);
        String summary;
        if (this.result == null) {
            summary = "Файлы не созданы.";
        } else {
            summary = "Файлов: " + this.result.exported.size()
                + " • модов: " + this.result.totalMods
                + " • в индексе: " + this.result.indexedMods
                + " • в overrides: " + this.result.overrideMods;
        }
        graphics.centeredText(this.font, fit(summary, maxWidth),
            this.width / 2, 26, 0xFFAAAAAA);
        if (this.result != null && this.result.safe) {
            graphics.centeredText(this.font,
                fit("Безопасная публикация: " + text(this.result.safePublicationId), maxWidth),
                this.width / 2, 38, 0xFFAAAAAA);
        }

        int y = 54;
        int bottom = this.listBottom;
        int shown = 0;
        for (String detail : this.details) {
            if (shown >= 6) {
                break;
            }
            for (String line : UiText.wrap(this.font, detail, maxWidth)) {
                if (y + 10 > bottom) {
                    break;
                }
                graphics.text(this.font, line, 12, y, 0xFFDDDDDD, false);
                y += 10;
            }
            shown++;
        }
        if (this.details.size() > shown) {
            if (y + 10 <= bottom) {
                graphics.text(this.font, "… и ещё " + (this.details.size() - shown)
                    + (this.detailsButtonVisible ? " (кнопка «Все подробности»)" : ""),
                    12, y, 0xFFAAAAAA, false);
            }
        }
        if (this.result != null && !this.result.safe) {
            String note = "Ключи, токены и служебные папки в архивы не включены.";
            if (y + 10 <= bottom) {
                y += 10;
                graphics.text(this.font, fit(note, maxWidth), 12, y, 0xFF888888, false);
            }
        }
        int statusY = this.height - 50;
        for (String line : UiText.wrap(this.font, this.status, maxWidth)) {
            if (statusY + 10 > this.height - 26) {
                return;
            }
            graphics.centeredText(this.font, line, this.width / 2, statusY, this.statusColor);
            statusY += 10;
        }
    }

    private String fit(String text, int maxWidth) {
        return UiText.fit(this.font, text, Math.max(8, maxWidth));
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty() ? exception.getClass().getSimpleName() : text;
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
