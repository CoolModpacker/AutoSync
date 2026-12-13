package dev.coolmodpacker.autosync.core;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * URL encoding helper that works on Java 8. The {@code Charset} overload of
 * {@link URLEncoder#encode(String, String)} only exists since Java 10.
 */
public final class Urls {

    private Urls() {
    }

    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
