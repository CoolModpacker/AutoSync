package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.List;

public final class CheckResult {

    public enum Status {
        CHECKING,
        UP_TO_DATE,
        UPDATE_AVAILABLE,
        IGNORED,
        NO_SELECTED_PACK,
        NO_VARIANT,
        BLOCKED,
        ERROR
    }

    public String currentModVersion;
    public SelfUpdate selfUpdate;
    public Status selfStatus = Status.CHECKING;
    public PackUpdate packUpdate;
    public Status packStatus = Status.CHECKING;
    public boolean hasSelectedPack;
    public String selectedPackName;
    public String currentPackVersion;
    public final List<String> errors = new ArrayList<>();

    public boolean hasUpdates() {
        return selfUpdate != null || packUpdate != null;
    }
}
