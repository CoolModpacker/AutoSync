package dev.coolmodpacker.autosync.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class ApplyResult {

    public final boolean restartRequired;
    public final int changedFiles;
    public final String message;
    public final List<String> warnings;
    public final Path backupDir;
    public final boolean manualInstall;
    public final Path manualJar;

    public ApplyResult(boolean restartRequired, int changedFiles, String message, List<String> warnings,
                       Path backupDir, boolean manualInstall, Path manualJar) {
        this.restartRequired = restartRequired;
        this.changedFiles = changedFiles;
        this.message = message;
        this.warnings = warnings == null ? new ArrayList<>() : warnings;
        this.backupDir = backupDir;
        this.manualInstall = manualInstall;
        this.manualJar = manualJar;
    }
}
