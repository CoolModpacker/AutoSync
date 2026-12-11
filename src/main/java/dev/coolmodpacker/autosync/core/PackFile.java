package dev.coolmodpacker.autosync.core;

import java.util.List;

public final class PackFile {

    public String path;
    public String url;
    public String sha512;
    public String content;
    public String encoding;
    public String modId;
    public String meta;
    public Long size;
    public List<String> delete;
}
