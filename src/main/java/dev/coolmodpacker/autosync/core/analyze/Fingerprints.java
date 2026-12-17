package dev.coolmodpacker.autosync.core.analyze;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * CurseForge file fingerprint (MurmurHash2, seed 1) over the file contents
 * with whitespace bytes 9, 10, 13 and 32 skipped.
 */
public final class Fingerprints {

    private Fingerprints() {
    }

    public static long of(Path file) throws IOException {
        return of(Files.readAllBytes(file));
    }

    public static long of(byte[] data) {
        return ofBytes(data) & 0xffffffffL;
    }

    public static int ofBytes(byte[] data) {
        if (data == null) {
            data = new byte[0];
        }
        int length = 0;
        for (byte value : data) {
            if (!isWhitespace(value)) {
                length++;
            }
        }
        byte[] filtered = new byte[length];
        int position = 0;
        for (byte value : data) {
            if (!isWhitespace(value)) {
                filtered[position++] = value;
            }
        }
        int m = 0x5bd1e995;
        int r = 24;
        int h = 1 ^ length;
        int offset = 0;
        int remaining = length;
        while (remaining >= 4) {
            int k = (filtered[offset] & 0xff)
                | ((filtered[offset + 1] & 0xff) << 8)
                | ((filtered[offset + 2] & 0xff) << 16)
                | ((filtered[offset + 3] & 0xff) << 24);
            k *= m;
            k ^= k >>> r;
            k *= m;
            h *= m;
            h ^= k;
            offset += 4;
            remaining -= 4;
        }
        if (remaining >= 3) {
            h ^= (filtered[offset + 2] & 0xff) << 16;
        }
        if (remaining >= 2) {
            h ^= (filtered[offset + 1] & 0xff) << 8;
        }
        if (remaining >= 1) {
            h ^= filtered[offset] & 0xff;
            h *= m;
        }
        h ^= h >>> 13;
        h *= m;
        h ^= h >>> 15;
        return h;
    }

    private static boolean isWhitespace(byte value) {
        return value == 9 || value == 10 || value == 13 || value == 32;
    }
}
