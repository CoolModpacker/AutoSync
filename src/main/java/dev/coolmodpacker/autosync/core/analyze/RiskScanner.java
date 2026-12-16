/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import dev.coolmodpacker.autosync.core.ProgressListener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Heuristic read-only risk scan. It looks for native and executable files,
 * process execution, shell commands, native library loading, class loading
 * from the network and plain HTTP addresses. This is a warning tool, not an
 * antivirus.
 */
public final class RiskScanner {

    private static final long MAX_CLASS_BYTES = 512L * 1024;
    private static final long MAX_JAR_BYTES = 4L * 1024 * 1024;
    private static final int MAX_RISKS = 80;

    private RiskScanner() {
    }

    public static void scan(Path gameDir, AnalysisResult result, ProgressListener listener) {
        if (result == null) {
            return;
        }
        result.risks.clear();
        for (Iterator<AnalysisResult.Issue> iterator = result.issues.iterator(); iterator.hasNext();) {
            AnalysisResult.Issue issue = iterator.next();
            if (issue.type != null && issue.type.startsWith("risk-")) {
                iterator.remove();
            }
        }
        Path mods = gameDir.resolve("mods").toAbsolutePath().normalize();
        int total = result.mods.size();
        for (int i = 0; i < total; i++) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            AnalysisResult.ModInfo mod = result.mods.get(i);
            if (listener != null) {
                listener.update("Риск-скан: "
                    + (mod.file == null ? "мод" : mod.file), i + 1, total);
            }
            if (mod.file == null) {
                continue;
            }
            Path jar = mods.resolve(mod.file).normalize();
            if (!jar.startsWith(mods) || !Files.isRegularFile(jar)) {
                continue;
            }
            scanJar(result, mod, jar);
            if (result.risks.size() >= MAX_RISKS) {
                break;
            }
        }
        result.stats.risks = result.risks.size();
    }

    private static void scanJar(AnalysisResult result, AnalysisResult.ModInfo mod, Path jar) {
        Set<String> seen = new HashSet<>();
        long budget = MAX_JAR_BYTES;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                if (result.risks.size() >= MAX_RISKS) {
                    return;
                }
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (entry.isDirectory()) {
                    continue;
                }
                if (isExecutable(lower)) {
                    addRisk(result, "warn", "risk-executable",
                        "Исполняемый или нативный файл: " + name, mod.file);
                    continue;
                }
                if (!lower.endsWith(".class")) {
                    continue;
                }
                long size = entry.getSize();
                if (size <= 0 || size > MAX_CLASS_BYTES || budget <= 0) {
                    continue;
                }
                long limit = Math.min(size, budget);
                byte[] bytes = readLimited(zip, entry, limit);
                budget -= bytes.length;
                String text = new String(bytes, StandardCharsets.ISO_8859_1)
                    .toLowerCase(Locale.ROOT);
                if (text.contains("getruntime") && text.contains("exec")
                    && seen.add("process")) {
                    addRisk(result, "warn", "risk-process",
                        "Код запускает внешние процессы: " + name, mod.file);
                }
                if (text.contains("processbuilder") && seen.add("process-builder")) {
                    addRisk(result, "warn", "risk-process",
                        "Код запускает внешние процессы: " + name, mod.file);
                }
                if ((text.contains("system.loadlibrary") || text.contains("system.load"))
                    && seen.add("native")) {
                    addRisk(result, "warn", "risk-native",
                        "Код загружает нативную библиотеку: " + name, mod.file);
                }
                if ((text.contains("powershell") || text.contains("cmd.exe")
                    || text.contains("/bin/sh") || text.contains("bash -c"))
                    && seen.add("shell")) {
                    addRisk(result, "warn", "risk-shell",
                        "Код вызывает командную оболочку: " + name, mod.file);
                }
                if (text.contains("urlclassloader") && seen.add("network-class")) {
                    addRisk(result, "warn", "risk-network",
                        "Код загружает классы из сети: " + name, mod.file);
                }
                if (text.contains("http://") && seen.add("http")) {
                    addRisk(result, "info", "risk-http",
                        "Незащищённый HTTP-адрес: " + name, mod.file);
                }
            }
        } catch (Exception exception) {
            String message = exception.getMessage() == null
                ? exception.getClass().getSimpleName() : exception.getMessage();
            addRisk(result, "info", "risk-error",
                "Не удалось проверить " + mod.file + ": " + message, mod.file);
        }
    }

    private static boolean isExecutable(String lower) {
        return lower.endsWith(".exe") || lower.endsWith(".dll") || lower.endsWith(".so")
            || lower.endsWith(".dylib") || lower.endsWith(".bat") || lower.endsWith(".cmd")
            || lower.endsWith(".ps1") || lower.endsWith(".sh") || lower.endsWith(".vbs")
            || lower.endsWith(".scr") || lower.endsWith(".msi");
    }

    private static byte[] readLimited(ZipFile zip, ZipEntry entry, long limit) throws IOException {
        try (InputStream input = zip.getInputStream(entry)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8 * 1024];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (total + read > limit) {
                    output.write(buffer, 0, (int) Math.max(0, limit - total));
                    break;
                }
                output.write(buffer, 0, read);
                total += read;
                if (total >= limit) {
                    break;
                }
            }
            return output.toByteArray();
        }
    }

    private static void addRisk(AnalysisResult result, String severity, String type,
                                String message, String file) {
        AnalysisResult.Risk risk = new AnalysisResult.Risk();
        risk.severity = severity;
        risk.type = type;
        risk.message = message;
        risk.file = file;
        result.risks.add(risk);
        result.issues.add(new AnalysisResult.Issue(severity, type, message, file));
    }
}
