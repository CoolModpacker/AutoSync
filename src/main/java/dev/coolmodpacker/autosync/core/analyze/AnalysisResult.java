/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AnalysisResult {

    public int schema = 1;
    public String generatedAt;
    public String gameDir;
    public List<ModInfo> mods = new ArrayList<>();
    public List<Issue> issues = new ArrayList<>();
    public List<UpdateInfo> updates = new ArrayList<>();
    public List<MissingDependency> missingDependencies = new ArrayList<>();
    public List<Risk> risks = new ArrayList<>();
    public Stats stats = new Stats();
    public Map<String, String> projectIds = new LinkedHashMap<>();

    public int count(String severity) {
        int count = 0;
        for (Issue issue : issues) {
            if (severity.equalsIgnoreCase(issue.severity)) {
                count++;
            }
        }
        return count;
    }

    public List<ModInfo> modsWithSide(String side) {
        List<ModInfo> result = new ArrayList<>();
        for (ModInfo mod : mods) {
            if (side.equalsIgnoreCase(mod.side)) {
                result.add(mod);
            }
        }
        return result;
    }

    public static final class Stats {
        public int total;
        public int client;
        public int server;
        public int both;
        public int unknown;
        public int broken;
        public int duplicateIds;
        public int duplicateFiles;
        public int missingDependencies;
        public int conflicts;
        public int updateable;
        public int risks;
    }

    public static final class ModInfo {
        public String file;
        public String modId;
        public String name;
        public String version;
        public String loader;
        public String side = "unknown";
        public String sha512;
        public Long size;
        public int classes;
        public int assets;
        public int data;
        public int mixins;
        public String error;
        public List<Dependency> dependencies = new ArrayList<>();
        public List<Dependency> breaks = new ArrayList<>();
    }

    public static final class Dependency {
        public String modId;
        public String versionRange;
        public boolean mandatory;
        public String type = "required";
        public String side = "BOTH";
    }

    public static final class Issue {
        public String severity;
        public String type;
        public String message;
        public String file;

        public Issue() {
        }

        public Issue(String severity, String type, String message, String file) {
            this.severity = severity;
            this.type = type;
            this.message = message;
            this.file = file;
        }
    }

    public static final class UpdateInfo {
        public String modId;
        public String currentVersion;
        public String latestVersion;
        public String downloadUrl;
        public String fileName;
        public String sha512;
        public Long size;
        public String projectId;
        public String localFile;
        public String error;
    }

    public static final class MissingDependency {
        public String modId;
        public String versionRange;
        public String requiredBy;
        public String file;
        public String side;
    }

    public static final class Risk {
        public String severity;
        public String type;
        public String message;
        public String file;
    }
}
