package dev.coolmodpacker.autosync.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.core.Http;
import net.minecraft.client.Minecraft;
//? if >=26.4 {
import net.minecraft.client.renderer.texture.Base64TextureProvider2d;
//?} else {
/*import net.minecraft.client.renderer.texture.DynamicTexture;
*///?}
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?} else {
/*import net.minecraft.resources.ResourceLocation;
*///?}

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Downloads pack images once and registers them as dynamic textures. Only
 * bounded images are accepted; the call itself never blocks the render thread.
 */
public final class PackIcons {

    public static final long MAX_ICON = 1L * 1024 * 1024;
    public static final long MAX_BANNER = 4L * 1024 * 1024;
    public static final long MAX_SCREENSHOT = 8L * 1024 * 1024;

    private static final Map<String, Object> TEXTURES = new HashMap<>();
    private static final Map<Object, int[]> SIZES = new HashMap<>();
    private static final Set<String> PENDING = new HashSet<>();
    private static final Set<String> FAILED = new HashSet<>();

    private PackIcons() {
    }

    public static Object get(String url) {
        return getWithLimit(url, MAX_ICON);
    }

    public static Object getWithLimit(String url, long maxBytes) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        String cacheKey = url + "#" + maxBytes;
        Object id = TEXTURES.get(cacheKey);
        if (id != null) {
            return id;
        }
        if (PENDING.contains(cacheKey) || FAILED.contains(cacheKey)) {
            return null;
        }
        PENDING.add(cacheKey);
        Thread thread = new Thread(() -> download(cacheKey, url, maxBytes), "AutoSync-image");
        thread.setDaemon(true);
        thread.start();
        return null;
    }

    static int[] size(Object texture) {
        return texture == null ? null : SIZES.get(texture);
    }

    private static void download(String cacheKey, String url, long maxBytes) {
        try {
            byte[] bytes = Http.getBytes(url, maxBytes);
            //? if >=1.20 {
            NativeImage image = NativeImage.read(bytes);
            //?} else {
            /*NativeImage image = NativeImage.read(new java.io.ByteArrayInputStream(bytes));
            *///?}
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null) {
                image.close();
                FAILED.add(cacheKey);
                return;
            }
            minecraft.execute(() -> register(cacheKey, image, bytes, minecraft));
        } catch (Exception exception) {
            FAILED.add(cacheKey);
            PENDING.remove(cacheKey);
            Constants.LOGGER.debug("Не удалось загрузить изображение {}", url, exception);
        }
    }

    private static void register(String cacheKey, NativeImage image, byte[] bytes, Minecraft minecraft) {
        try {
            int imageWidth = image.getWidth();
            int imageHeight = image.getHeight();
            Object id;
            //? if >=26.4 {
            id = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "packicon/" + key(cacheKey));
            image.close();
            String encoded = java.util.Base64.getEncoder().encodeToString(bytes);
            minecraft.getTextureManager().registerProvider((Identifier) id,
                new Base64TextureProvider2d(encoded));
            minecraft.getTextureManager().getTexture((Identifier) id);
            //?} else if >=1.21.11 {
            /*id = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "packicon/" + key(cacheKey));
            DynamicTexture texture = new DynamicTexture(() -> "AutoSync pack image", image);
            minecraft.getTextureManager().register((Identifier) id, texture);
            *///?} else {
            /*id = ResourceLocation.tryParse(Constants.MOD_ID + ":packicon/" + key(cacheKey));
            DynamicTexture texture = new DynamicTexture(image);
            minecraft.getTextureManager().register((ResourceLocation) id, texture);
            *///?}
            SIZES.put(id, new int[] {imageWidth, imageHeight});
            TEXTURES.put(cacheKey, id);
        } catch (Exception exception) {
            try {
                image.close();
            } catch (Exception ignored) {
                // The image may already be owned by the texture manager.
            }
            FAILED.add(cacheKey);
            Constants.LOGGER.warn("Не удалось зарегистрировать изображение {}", cacheKey, exception);
        } finally {
            PENDING.remove(cacheKey);
        }
    }

    private static String key(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                result.append(String.format("%02x", hash[i] & 0xff));
            }
            return result.toString();
        } catch (Exception exception) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
