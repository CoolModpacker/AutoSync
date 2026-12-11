package dev.coolmodpacker.autosync.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public final class Json {

    public static final Gson GSON = new GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()
        .create();

    private Json() {
    }

    public static JsonObject object(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    public static <T> T read(JsonObject object, Class<T> type) {
        return GSON.fromJson(object, type);
    }

    public static String write(Object value) {
        return GSON.toJson(value);
    }
}
