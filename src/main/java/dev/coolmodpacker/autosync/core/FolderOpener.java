package dev.coolmodpacker.autosync.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Opens a folder in the system file manager on Windows, macOS, Linux and
 * Android. Android is detected through the runtime / Build class and uses
 * {@code am start} with an {@code android.intent.action.VIEW} intent; the
 * Intent class is probed reflectively so the shared jar still loads on a
 * desktop JVM without Android classes.
 */
public final class FolderOpener {

    private FolderOpener() {
    }

    public static void open(Path folder) throws IOException {
        if (folder == null) {
            throw new IOException("Не указана папка для открытия");
        }
        Path target = folder.toAbsolutePath().normalize();
        if (!Files.exists(target)) {
            throw new IOException("Папка не найдена: " + target);
        }
        if (!Files.isDirectory(target)) {
            target = target.getParent();
        }
        if (target == null) {
            throw new IOException("Не удалось определить папку");
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        List<String[]> attempts = new ArrayList<>();
        if (os.contains("win")) {
            attempts.add(new String[] {"explorer.exe", target.toString()});
            attempts.add(new String[] {"explorer", target.toString()});
        } else if (os.contains("mac") || os.contains("darwin")) {
            attempts.add(new String[] {"open", target.toString()});
        } else {
            if (isAndroid()) {
                String uri = androidUri(target);
                // Probe Intent reflectively; it is present on Android runtimes.
                try {
                    Class.forName("android.content.Intent");
                    Class.forName("android.net.Uri");
                } catch (Throwable ignored) {
                    // Still try the am command below; some runtimes hide classes.
                }
                attempts.add(new String[] {"/system/bin/am", "start", "-a",
                    "android.intent.action.VIEW", "-t", "resource/folder", "-d", uri});
                attempts.add(new String[] {"/system/bin/am", "start", "-a",
                    "android.intent.action.VIEW", "-d", uri});
                attempts.add(new String[] {"am", "start", "-a", "android.intent.action.VIEW",
                    "-t", "resource/folder", "-d", uri});
                attempts.add(new String[] {"am", "start", "-a", "android.intent.action.VIEW",
                    "-d", uri});
            }
            attempts.add(new String[] {"xdg-open", target.toString()});
            attempts.add(new String[] {"gio", "open", target.toString()});
        }
        List<String> failures = new ArrayList<>();
        for (String[] command : attempts) {
            try {
                if (run(command)) {
                    return;
                }
                failures.add(command[0] + ": команда завершилась с ошибкой");
            } catch (Exception exception) {
                failures.add(command[0] + ": " + message(exception));
            }
        }
        throw new IOException("Не удалось открыть папку. Скопируйте путь и откройте вручную. "
            + String.join("; ", failures));
    }

    public static boolean isAndroid() {
        String vm = System.getProperty("java.vm.name", "").toLowerCase(Locale.ROOT);
        String vendor = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT);
        if (vm.contains("dalvik") || vm.contains("art") || vendor.contains("android")) {
            return true;
        }
        if (System.getenv("ANDROID_ROOT") != null || System.getenv("ANDROID_DATA") != null) {
            return true;
        }
        if (Files.isExecutable(java.nio.file.Paths.get("/system/bin/am"))) {
            return true;
        }
        try {
            Class.forName("android.os.Build");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String androidUri(Path folder) {
        String path = folder.toString().replace('\\', '/');
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        StringBuilder encoded = new StringBuilder("file://");
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '/' || c == '-' || c == '_'
                || c == '.' || c == '~') {
                encoded.append(c);
            } else {
                byte[] bytes = String.valueOf(c).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                for (byte value : bytes) {
                    encoded.append('%').append(String.format(Locale.ROOT, "%02X", value & 0xff));
                }
            }
        }
        return encoded.toString();
    }

    private static boolean run(String[] command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream input = process.getInputStream()) {
                byte[] buffer = new byte[1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (output.size() < 8192) {
                        output.write(buffer, 0, read);
                    }
                }
            } catch (IOException ignored) {
                // Output is only used for diagnostics.
            }
        }, "AutoSync-folder-open");
        reader.setDaemon(true);
        reader.start();
        boolean exited = process.waitFor(4, TimeUnit.SECONDS);
        if (!exited) {
            // A file manager wrapper may stay in the foreground; treat that as success.
            return true;
        }
        reader.join(500L);
        int code = process.exitValue();
        String text = new String(output.toByteArray(), java.nio.charset.StandardCharsets.UTF_8)
            .trim().toLowerCase(Locale.ROOT);
        if (code != 0) {
            return false;
        }
        if (text.contains("error") || text.contains("exception")
            || text.contains("unable") || text.contains("not found")) {
            return false;
        }
        return true;
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
            ? exception.getClass().getSimpleName() : text;
    }
}
