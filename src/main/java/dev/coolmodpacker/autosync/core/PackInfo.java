package dev.coolmodpacker.autosync.core;

public final class PackInfo {

    public String id;
    public String name;
    public String description;
    public String repo;
    public String branch;
    public String icon;

    public String branchOrDefault() {
        return branch == null || branch.isBlank() ? "main" : branch;
    }

    public String displayName() {
        return name == null || name.isBlank() ? id : name;
    }

    public boolean isValid() {
        return id != null && !id.isBlank()
            && repo != null && repo.matches("(?i:CoolModpacker)/[A-Za-z0-9_.-]+");
    }
}
