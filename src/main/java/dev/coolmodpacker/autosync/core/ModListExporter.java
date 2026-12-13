package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public final class ModListExporter {

    private ModListExporter() {
    }

    public static Export export(Path gameDir) throws IOException {
        Path modsDir = gameDir.resolve("mods");
        List<Path> files = new ArrayList<>();
        if (Files.isDirectory(modsDir)) {
            try (Stream<Path> stream = Files.list(modsDir)) {
                stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
                    .forEach(files::add);
            }
        }
        Path exportDir = StateStore.directory(gameDir).resolve("exports");
        Files.createDirectories(exportDir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path target = exportDir.resolve("mods-" + stamp + ".txt");
        StringBuilder text = new StringBuilder();
        text.append("AutoSync: список файлов mods\n");
        text.append("Папка: ").append(modsDir.toAbsolutePath()).append('\n');
        text.append("Файлов: ").append(files.size()).append("\n\n");
        for (Path file : files) {
            long size = Files.size(file);
            String hash = Hashes.sha512(file);
            text.append(file.getFileName()).append('\t')
                .append(size).append('\t')
                .append(hash).append('\n');
        }
        Io.write(target, text.toString(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        return new Export(target, files.size());
    }

    public static final class Export {
        private final Path file;
        private final int count;

        public Export(Path file, int count) {
            this.file = file;
            this.count = count;
        }

        public Path file() {
            return this.file;
        }

        public int count() {
            return this.count;
        }
    }
}
