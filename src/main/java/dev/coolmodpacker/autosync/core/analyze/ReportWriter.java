/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.StateStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import dev.coolmodpacker.autosync.core.Io;

public final class ReportWriter {

    private ReportWriter() {
    }

    public static Path writeJson(Path gameDir, AnalysisResult result) throws IOException {
        Path path = reportPath(gameDir, "json");
        Io.write(path, Json.write(result) + "\n");
        return path;
    }

    public static Path writeHtml(Path gameDir, AnalysisResult result) throws IOException {
        Path path = reportPath(gameDir, "html");
        Io.write(path, html(result));
        return path;
    }

    private static Path reportPath(Path gameDir, String extension) throws IOException {
        Path directory = StateStore.directory(gameDir).resolve("reports");
        Files.createDirectories(directory);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        return directory.resolve("analysis-" + stamp + "." + extension);
    }

    private static String html(AnalysisResult result) {
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html lang=\"ru\"><head><meta charset=\"utf-8\">")
            .append("<title>AutoSync — анализ сборки</title><style>")
            .append("body{font-family:system-ui,Segoe UI,Arial,sans-serif;margin:2rem;background:#171a21;color:#e6e6e6}")
            .append("table{border-collapse:collapse;width:100%;margin:1rem 0}th,td{border:1px solid #333;padding:.4rem .6rem;text-align:left}")
            .append("th{background:#232833}code{color:#9fd3ff}.error{color:#ff7b7b}.warn{color:#ffd166}.ok{color:#8ee28e}")
            .append("h1,h2{font-weight:600}</style></head><body>");
        html.append("<h1>Анализ сборки</h1>");
        html.append("<p>Сгенерировано: ").append(escape(result.generatedAt)).append("<br>Папка: <code>")
            .append(escape(result.gameDir)).append("</code></p>");
        html.append("<h2>Сводка</h2><table><tr><th>Всего модов</th><td>").append(result.stats.total)
            .append("</td></tr><tr><th>Клиентские</th><td>").append(result.stats.client)
            .append("</td></tr><tr><th>Серверные</th><td>").append(result.stats.server)
            .append("</td></tr><tr><th>Общие</th><td>").append(result.stats.both)
            .append("</td></tr><tr><th>Неизвестные</th><td>").append(result.stats.unknown)
            .append("</td></tr><tr><th>Битые</th><td>").append(result.stats.broken)
            .append("</td></tr><tr><th>Дубликаты modId</th><td>").append(result.stats.duplicateIds)
            .append("</td></tr><tr><th>Одинаковые файлы</th><td>").append(result.stats.duplicateFiles)
            .append("</td></tr><tr><th>Нет зависимостей</th><td>").append(result.stats.missingDependencies)
            .append("</td></tr><tr><th>Конфликты</th><td>").append(result.stats.conflicts)
            .append("</td></tr><tr><th>Риски</th><td>").append(result.stats.risks)
            .append("</td></tr></table>");

        html.append("<h2>Проблемы</h2>");
        if (result.issues.isEmpty()) {
            html.append("<p class=\"ok\">Проблем не найдено.</p>");
        } else {
            html.append("<table><tr><th>Уровень</th><th>Тип</th><th>Файл</th><th>Описание</th></tr>");
            for (AnalysisResult.Issue issue : result.issues) {
                html.append("<tr><td class=\"").append(severity(issue.severity)).append("\">")
                    .append(escape(issue.severity)).append("</td><td>").append(escape(issue.type))
                    .append("</td><td><code>").append(escape(issue.file)).append("</code></td><td>")
                    .append(escape(issue.message)).append("</td></tr>");
            }
            html.append("</table>");
        }

        html.append("<h2>Моды</h2><table><tr><th>Файл</th><th>ID</th><th>Название</th><th>Версия</th>")
            .append("<th>Загрузчик</th><th>Сторона</th><th>Зависимости</th></tr>");
        for (AnalysisResult.ModInfo mod : result.mods) {
            html.append("<tr><td><code>").append(escape(mod.file)).append("</code></td><td>")
                .append(escape(mod.modId)).append("</td><td>").append(escape(mod.name))
                .append("</td><td>").append(escape(mod.version)).append("</td><td>")
                .append(escape(mod.loader)).append("</td><td>").append(escape(mod.side))
                .append("</td><td>");
            if (mod.dependencies != null) {
                for (AnalysisResult.Dependency dependency : mod.dependencies) {
                    html.append(escape(dependency.modId)).append(' ');
                }
            }
            html.append("</td></tr>");
        }
        html.append("</table>");

        if (!result.updates.isEmpty()) {
            html.append("<h2>Обновления модов</h2><table><tr><th>ID</th><th>Сейчас</th><th>Новая</th>")
                .append("<th>Файл</th></tr>");
            for (AnalysisResult.UpdateInfo update : result.updates) {
                html.append("<tr><td>").append(escape(update.modId)).append("</td><td>")
                    .append(escape(update.currentVersion)).append("</td><td>")
                    .append(escape(update.latestVersion == null ? update.error : update.latestVersion))
                    .append("</td><td><code>").append(escape(update.fileName)).append("</code></td></tr>");
            }
            html.append("</table>");
        }
        html.append("<p><small>Анализ: Auto-Modpacker (MIT), A Simple Block.</small></p>");
        html.append("</body></html>");
        return html.toString();
    }

    private static String severity(String value) {
        if (value == null) {
            return "";
        }
        switch (value.toLowerCase(Locale.ROOT)) {
            case "error":
                return "error";
            case "warn":
                return "warn";
            default:
                return "ok";
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;");
    }
}
