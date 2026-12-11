package dev.coolmodpacker.autosync.core;

public interface ProgressListener {

    void update(String message, long done, long total);
}
