package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ApplyResult;
import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;

public class ProgressScreen extends Screen {

    @FunctionalInterface
    public interface Task {
        ApplyResult run(ProgressListener listener) throws Exception;
    }

    private final Screen returnScreen;
    private final State state;
    private final String heading;
    private final Task task;
    private volatile String message = "Подготовка...";
    private volatile long done;
    private volatile long total = -1;
    private volatile boolean started;
    private volatile boolean finished;

    public ProgressScreen(Screen returnScreen, State state, String heading, Task task) {
        super(Component.literal(heading));
        this.returnScreen = returnScreen;
        this.state = state;
        this.heading = heading;
        this.task = task;
    }

    @Override
    protected void init() {
        if (this.started) {
            return;
        }
        this.started = true;
        Thread thread = new Thread(() -> {
            try {
                ApplyResult result = this.task.run((text, current, maximum) -> {
                    this.message = text;
                    this.done = current;
                    this.total = maximum;
                });
                this.finished = true;
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> this.showResult(result));
                }
            } catch (Exception exception) {
                this.finished = true;
                String text = exception.getMessage() == null
                    ? exception.getClass().getSimpleName()
                    : exception.getMessage();
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> ScreenUtil.setScreen(new MessageScreen(this.returnScreen,
                        "Ошибка обновления", java.util.List.of(text), "Назад")));
                }
            }
        }, "AutoSync-apply");
        thread.setDaemon(true);
        thread.start();
    }

    private void showResult(ApplyResult result) {
        if (result.restartRequired) {
            ScreenUtil.setScreen(new RestartScreen(this.returnScreen, this.state, result));
            return;
        }
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add(result.message);
        if (result.warnings != null) {
            lines.addAll(result.warnings);
        }
        ScreenUtil.setScreen(new MessageScreen(new AutoSyncScreen(this.returnScreen, this.state),
            "Готово", lines, "Назад"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.heading, this.width / 2, 24, 0xFFFFFF);
        graphics.drawCenteredString(this.font, this.message, this.width / 2, 60, 0xDDDDDD);

        int barWidth = Math.min(260, this.width - 50);
        int x = this.width / 2 - barWidth / 2;
        int y = 92;
        graphics.fill(x - 1, y - 1, x + barWidth + 1, y + 11, 0xFF000000);
        graphics.fill(x, y, x + barWidth, y + 10, 0xFF444444);
        if (this.total > 0) {
            int filled = (int) Math.min(barWidth, this.done * barWidth / this.total);
            graphics.fill(x, y, x + filled, y + 10, 0xFF55FF55);
        } else {
            graphics.fill(x, y, x + barWidth / 3, y + 10, 0xFF55FF55);
        }
        String progress;
        if (this.total > 0) {
            progress = Math.min(100, this.done * 100 / this.total) + "%";
            progress += "  " + formatBytes(this.done) + " / " + formatBytes(this.total);
        } else {
            progress = formatBytes(this.done);
        }
        graphics.drawCenteredString(this.font, progress, this.width / 2, y + 18, 0xAAAAAA);
        graphics.drawCenteredString(this.font, "Не закрывайте игру во время обновления",
            this.width / 2, y + 42, 0xFFFF55);
    }

    @Override
    public void onClose() {
        if (this.finished) {
            ScreenUtil.setScreen(this.returnScreen);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }
}
