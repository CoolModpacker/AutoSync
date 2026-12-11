package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.List;

public final class PackManifest {

    public int schema;
    public String version;
    public String minecraft;
    public String loader;
    public List<String> allowedRoots;
    public List<PackFile> files = new ArrayList<>();
    public List<String> delete = new ArrayList<>();
}
