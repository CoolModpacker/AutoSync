package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ApplyResult;
import dev.coolmodpacker.autosync.core.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Shown after files were changed. The update only becomes active after a
 * full game exit and a new launch, so the screen says that explicitly and
 * offers either to quit now or continue without restarting.
 */
public class RestartScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private final ApplyResult result;

    public RestartScreen(Screen parent, State state, ApplyResult result) {
        super(UiText.literal("Нужен перезапуск"));
        this.parent = parent;
        this.state = state;
        this.result = result;
    }

    @Override
    protected void init() {
        int gap = 4;
        int available = Math.max(120, this.width - 16);
        int width = Math.max(56, (available - gap) / 2);
        int total = width * 2 + gap;
        int left = this.width / 2 - total / 2;
        int y = this.height - 26;

        Button quit = Buttons.builder(UiText.literal(UiText.fit(this.font,
                "Выйти из игры", width - 8)),
                button -> {
                    Minecraft minecraft = Minecraft.getInstance();
                    if (minecraft != null) {
                        minecraft.stop();
                    }
                })
            .tooltip(UiText.literal("Полностью закрыть игру; после нового запуска обновление начнёт работать"))
            .bounds(left, y, width, 20).build();
        addRenderableWidget(quit);

        Button keep = Buttons.builder(UiText.literal(UiText.fit(this.font,
                "Продолжить без перезапуска", width - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .tooltip(UiText.literal(
                "Файлы уже обновлены на диске, но применятся только после полного выхода из игры и нового запуска"))
            .bounds(left + width + gap, y, width, 20).build();
        addRenderableWidget(keep);
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, UiText.fit(this.font, "Нужен перезапуск игры", maxWidth),
            this.width / 2, 16, 0xFFFF55);

        List<String> lines = new ArrayList<>();
        lines.add("Файлы уже записаны на диск, но игра всё ещё использует старые классы и файлы. "
            + "Обновление начнёт работать только после полного выхода из игры и нового запуска. "
            + "Возврата в главное меню или закрытия мира недостаточно.");
        if (this.result != null) {
            if (this.result.message != null && !this.result.message.trim().isEmpty()) {
                lines.add(this.result.message);
            }
            if (this.result.manualInstall && this.result.manualJar != null) {
                lines.add("Новый jar: " + this.result.manualJar.toAbsolutePath());
            }
            if (this.result.backupDir != null) {
                lines.add("Резервная копия: " + this.result.backupDir.toAbsolutePath());
            }
            if (this.result.warnings != null) {
                lines.addAll(this.result.warnings);
            }
        }
        lines.add("Кнопка «Продолжить без перезапуска» оставит обновлённые файлы на диске; "
            + "они применятся при следующем запуске игры.");

        int y = 38;
        int bottom = this.height - 34;
        for (String line : lines) {
            for (String wrapped : UiText.wrap(this.font, line, maxWidth)) {
                if (y + 10 > bottom) {
                    return;
                }
                graphics.centeredText(this.font, wrapped, this.width / 2, y, 0xDDDDDD);
                y += 10;
            }
            y += 4;
        }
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
