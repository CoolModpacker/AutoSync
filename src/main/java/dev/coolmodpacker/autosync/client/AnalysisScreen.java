/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.Analyzer;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;
import dev.coolmodpacker.autosync.core.analyze.ReportWriter;
import dev.coolmodpacker.autosync.core.analyze.RiskScanner;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only Auto-Modpacker analysis: sides, dependencies, conflicts,
 * duplicates, broken jars and mod updates. Never changes the pack.
 */
public class AnalysisScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private AnalysisResult result;
    private boolean busy;
    private String status = "Нажмите «Сканировать», чтобы проверить mods и config";

    public AnalysisScreen(Screen parent, State state) {
        super(UiText.literal("AM — анализ сборки"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(160, (this.width - 40 - gap * 2) / 3);
        int left = this.width / 2 - (width * 3 + gap * 2) / 2;
        int y = 32;
        addRenderableWidget(Buttons.builder(UiText.literal("Сканировать"), button -> scan())
            .bounds(left, y, width, 20).build());
        Button updates = Buttons.builder(UiText.literal("Обновления модов"), button -> checkUpdates())
            .bounds(left + width + gap, y, width, 20).build();
        updates.active = this.result != null && !this.busy;
        addRenderableWidget(updates);
        Button report = Buttons.builder(UiText.literal("Подробный отчёт"), button -> {
            if (this.result != null) {
                ScreenUtil.setScreen(new AnalysisReportScreen(this, this.result));
            }
        }).bounds(left + (width + gap) * 2, y, width, 20).build();
        report.active = this.result != null;
        addRenderableWidget(report);

        int secondWidth = Math.min(150, (this.width - 40 - gap) / 2);
        int secondLeft = this.width / 2 - (secondWidth * 2 + gap) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Отчёт JSON"), button -> writeReport(false))
            .bounds(secondLeft, y + 24, secondWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Отчёт HTML"), button -> writeReport(true))
            .bounds(secondLeft + secondWidth + gap, y + 24, secondWidth, 20).build());

        int thirdWidth = Math.min(130, (this.width - 30 - gap * 2) / 3);
        int thirdLeft = this.width / 2 - (thirdWidth * 3 + gap * 2) / 2;
        Button manifest = Buttons.builder(UiText.literal("Манифест"), button ->
            ScreenUtil.setScreen(new ManifestExportScreen(this, this.state, this.result)))
            .bounds(thirdLeft, y + 48, thirdWidth, 20).build();
        manifest.active = this.result != null;
        addRenderableWidget(manifest);
        addRenderableWidget(Buttons.builder(UiText.literal("Публикации"), button ->
            ScreenUtil.setScreen(new PublicationsScreen(this, this.state)))
            .bounds(thirdLeft + thirdWidth + gap, y + 48, thirdWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Поиск класса"), button ->
            ScreenUtil.setScreen(new ClassSearchScreen(this, this.result)))
            .bounds(thirdLeft + (thirdWidth + gap) * 2, y + 48, thirdWidth, 20).build());

        int fourthWidth = Math.min(130, (this.width - 30 - gap * 2) / 3);
        int fourthLeft = this.width / 2 - (fourthWidth * 3 + gap * 2) / 2;
        Button risk = Buttons.builder(UiText.literal("Риск-скан"), button -> riskScan())
            .tooltip(UiText.literal("Проверить jar на опасные файлы и вызовы"))
            .bounds(fourthLeft, y + 72, fourthWidth, 20).build();
        risk.active = this.result != null && !this.busy;
        addRenderableWidget(risk);
        Button crash = Buttons.builder(UiText.literal("Краш-лог"), button ->
            ScreenUtil.setScreen(new CrashReportScreen(this, this.result)))
            .tooltip(UiText.literal("Разобрать последний файл из crash-reports"))
            .bounds(fourthLeft + fourthWidth + gap, y + 72, fourthWidth, 20).build();
        crash.active = !this.busy;
        addRenderableWidget(crash);
        Button history = Buttons.builder(UiText.literal("История"), button ->
            ScreenUtil.setScreen(new AnalysisHistoryScreen(this, this.state, true)))
            .tooltip(UiText.literal("Снимки анализа только для чтения"))
            .bounds(fourthLeft + (fourthWidth + gap) * 2, y + 72, fourthWidth, 20).build();
        history.active = !this.busy;
        addRenderableWidget(history);

        int bottomGap = 4;
        int bottomWidth = Math.min(150, (this.width - 30 - bottomGap) / 2);
        int bottomLeft = this.width / 2 - bottomWidth - bottomGap / 2;
        Button treeButton = Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Дерево зависимостей", bottomWidth - 8)),
                button -> {
                    if (this.result != null) {
                        ScreenUtil.setScreen(new DependencyTreeScreen(this, this.result));
                    }
                })
            .bounds(bottomLeft, this.height - 28, bottomWidth, 20).build();
        treeButton.active = this.result != null && !this.busy;
        addRenderableWidget(treeButton);
        addRenderableWidget(Buttons.builder(UiText.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(bottomLeft + bottomWidth + bottomGap, this.height - 28,
                bottomWidth, 20).build());
    }

    private void scan() {
        if (this.busy) {
            return;
        }
        this.busy = true;
        this.status = "Сканирование mods...";
        this.rebuild();
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            AnalysisResult scanned;
            try {
                scanned = Analyzer.scan(gameDir, new ProgressListener() {
                    @Override
                    public void update(String message, long done, long total) {
                        AnalysisScreen.this.status = message;
                    }
                });
            } catch (Exception exception) {
                scanned = null;
                this.status = "Ошибка анализа: " + message(exception);
            }
            AnalysisResult finalResult = scanned;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    if (finalResult != null) {
                        this.result = finalResult;
                        this.status = "Готово: " + finalResult.stats.total + " модов, проблем: "
                            + finalResult.issues.size() + ", обновлений: " + finalResult.stats.updateable;
                    }
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-analysis");
        thread.setDaemon(true);
        thread.start();
    }

    private void checkUpdates() {
        if (this.result == null || this.busy) {
            return;
        }
        this.busy = true;
        this.status = "Проверка обновлений модов...";
        this.rebuild();
        AnalysisResult captured = this.result;
        String loader = PlatformHelper.getInstance().getPlatformName();
        String gameVersion = PlatformHelper.getInstance().getMinecraftVersion();
        Thread thread = new Thread(() -> {
            try {
                ModrinthClient.checkUpdates(captured, loader, gameVersion, new ProgressListener() {
                    @Override
                    public void update(String message, long done, long total) {
                        AnalysisScreen.this.status = message;
                    }
                });
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.busy = false;
                        int failed = captured.updates.size() - captured.stats.updateable;
                        this.status = "Обновлений: " + captured.stats.updateable
                            + (failed > 0 ? " • не проверено: " + failed : "");
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            } catch (Exception exception) {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.busy = false;
                        this.status = "Ошибка проверки: " + message(exception);
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            }
        }, "AutoSync-mod-updates");
        thread.setDaemon(true);
        thread.start();
    }

    private void riskScan() {
        if (this.result == null || this.busy) {
            return;
        }
        this.busy = true;
        this.status = "Риск-скан jar...";
        this.rebuild();
        AnalysisResult captured = this.result;
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            try {
                RiskScanner.scan(gameDir, captured, new ProgressListener() {
                    @Override
                    public void update(String message, long done, long total) {
                        AnalysisScreen.this.status = message;
                    }
                });
                int risks = captured.risks.size();
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.busy = false;
                        this.status = "Риск-скан: найдено " + risks
                            + (risks == 0 ? " • подозрений нет" : " • подробности в отчёте");
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            } catch (Exception exception) {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.execute(() -> {
                        this.busy = false;
                        this.status = "Ошибка риск-скана: " + message(exception);
                        if (ScreenUtil.currentScreen() == this) {
                            this.rebuild();
                        }
                    });
                }
            }
        }, "AutoSync-risk-scan");
        thread.setDaemon(true);
        thread.start();
    }

    private void writeReport(boolean html) {
        if (this.result == null || this.busy) {
            return;
        }
        this.busy = true;
        this.status = "Запись отчёта...";
        this.rebuild();
        AnalysisResult captured = this.result;
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            String text;
            try {
                Path path = html ? ReportWriter.writeHtml(gameDir, captured)
                    : ReportWriter.writeJson(gameDir, captured);
                text = "Отчёт: " + gameDir.relativize(path);
            } catch (Exception exception) {
                text = "Ошибка отчёта: " + message(exception);
            }
            String finalText = text;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.busy = false;
                    this.status = finalText;
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-report");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "AM — анализ Auto-Modpacker", this.width / 2, 14, 0xFFFFFF);
        if (this.result != null) {
            AnalysisResult.Stats stats = this.result.stats;
            String summary = "Модов: " + stats.total + " • клиент: " + stats.client
                + " • сервер: " + stats.server + " • общие: " + stats.both;
            graphics.centeredText(this.font, UiText.shortText(summary, 78),
                this.width / 2, 132, 0xFFE0E0E0);
            String issues = "Ошибки: " + this.result.count("error") + " • предупреждения: "
                + this.result.count("warn")
                + (this.result.stats.risks > 0 ? " • риски: " + this.result.stats.risks : "")
                + " • обновления: " + this.result.stats.updateable;
            graphics.centeredText(this.font, UiText.shortText(issues, 78),
                this.width / 2, 144, 0xFFFFAA);
            int y = 164;
            int shown = 0;
            for (AnalysisResult.Issue issue : this.result.issues) {
                if (shown >= 5 || y > this.height - 52) {
                    break;
                }
                int color = "error".equalsIgnoreCase(issue.severity) ? 0xFF7777 : 0xFFCC77;
                graphics.text(this.font, UiText.shortText("• " + issue.message, 84),
                    24, y, color, false);
                y += 11;
                shown++;
            }
            if (this.result.issues.isEmpty()) {
                graphics.text(this.font, "Проблем не найдено.", 24, y, 0x55FF55, false);
            }
        }
        for (String line : UiText.wrap(this.status, 78)) {
            graphics.centeredText(this.font, line, this.width / 2, this.height - 46, 0xFFAAAAAA);
        }
        graphics.centeredText(this.font, "Анализ: Auto-Modpacker (MIT), A Simple Block",
            this.width / 2, this.height - 14, 0xFF777777);
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
