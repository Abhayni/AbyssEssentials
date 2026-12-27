package com.abysslauncher.essentials.screenshots;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

/**
 * Asynchronous, bounded thumbnail & preview texture cache for ScreenshotManagerScreen.
 * Downscales thumbnails off the render thread and destroys all GPU textures cleanly on dispose().
 */
public final class ScreenshotTextureCache {
    private static final int MAX_THUMB_W = 240;
    private static final int MAX_THUMB_H = 135;
    private static final int MAX_PREVIEW_W = 1280;
    private static final int MAX_PREVIEW_H = 720;
    private static final int MAX_THUMBS = 48;
    private static final AtomicInteger SEQ = new AtomicInteger();

    private final ExecutorService loader = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "abyss-screenshot-loader");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, LoadedTexture> thumbs = new LinkedHashMap<>(32, 0.75f, true);
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final Set<String> failed = ConcurrentHashMap.newKeySet();

    private volatile String activePreviewKey = "";
    private volatile LoadedTexture activePreview;
    private volatile boolean disposed;

    public synchronized LoadedTexture getThumbnail(MinecraftClient client, ScreenshotStore.ScreenshotEntry entry) {
        if (disposed || client == null || entry == null) return null;
        String key = entry.fileName() + "@" + entry.lastModifiedMs();
        LoadedTexture cached = thumbs.get(key);
        if (cached != null) return cached;
        if (failed.contains(key) || !pending.add(key)) return null;

        loader.submit(() -> {
            if (disposed) {
                pending.remove(key);
                return;
            }
            NativeImage image = decodeAndScale(entry.path(), MAX_THUMB_W, MAX_THUMB_H);
            if (image == null) {
                failed.add(key);
                pending.remove(key);
                return;
            }
            int w = image.getWidth();
            int h = image.getHeight();
            client.execute(() -> {
                if (disposed) {
                    image.close();
                    pending.remove(key);
                    return;
                }
                try {
                    Identifier id = Identifier.of("abyss_essentials", "screenshots/thumb_" + SEQ.incrementAndGet());
                    client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(image));
                    synchronized (this) {
                        evictThumbsIfNeeded(client);
                        thumbs.put(key, new LoadedTexture(id, w, h));
                    }
                } catch (RuntimeException ex) {
                    image.close();
                    failed.add(key);
                } finally {
                    pending.remove(key);
                }
            });
        });
        return null;
    }

    public LoadedTexture getPreview(MinecraftClient client, ScreenshotStore.ScreenshotEntry entry) {
        if (disposed || client == null || entry == null) return null;
        String key = "prev:" + entry.fileName() + "@" + entry.lastModifiedMs();
        if (key.equals(activePreviewKey) && activePreview != null) {
            return activePreview;
        }
        if (pending.add(key)) {
            activePreviewKey = key;
            final LoadedTexture old = activePreview;
            activePreview = null;
            if (old != null) {
                client.execute(() -> safeDestroy(client, old.id()));
            }
            loader.submit(() -> {
                if (disposed || !key.equals(activePreviewKey)) {
                    pending.remove(key);
                    return;
                }
                NativeImage image = decodeAndScale(entry.path(), MAX_PREVIEW_W, MAX_PREVIEW_H);
                if (image == null) {
                    pending.remove(key);
                    return;
                }
                int w = image.getWidth();
                int h = image.getHeight();
                client.execute(() -> {
                    if (disposed || !key.equals(activePreviewKey)) {
                        image.close();
                        pending.remove(key);
                        return;
                    }
                    try {
                        Identifier id = Identifier.of("abyss_essentials", "screenshots/preview_" + SEQ.incrementAndGet());
                        client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(image));
                        activePreview = new LoadedTexture(id, w, h);
                    } catch (RuntimeException ex) {
                        image.close();
                    } finally {
                        pending.remove(key);
                    }
                });
            });
        }
        return null;
    }

    public void clearPreview(MinecraftClient client) {
        activePreviewKey = "";
        LoadedTexture old = activePreview;
        activePreview = null;
        if (old != null && client != null) {
            client.execute(() -> safeDestroy(client, old.id()));
        }
    }

    public void dispose(MinecraftClient client) {
        disposed = true;
        loader.shutdownNow();
        clearPreview(client);
        synchronized (this) {
            if (client != null) {
                for (LoadedTexture tex : thumbs.values()) {
                    safeDestroy(client, tex.id());
                }
            }
            thumbs.clear();
        }
        pending.clear();
        failed.clear();
    }

    private void evictThumbsIfNeeded(MinecraftClient client) {
        Iterator<Map.Entry<String, LoadedTexture>> it = thumbs.entrySet().iterator();
        while (thumbs.size() >= MAX_THUMBS && it.hasNext()) {
            LoadedTexture old = it.next().getValue();
            it.remove();
            safeDestroy(client, old.id());
        }
    }

    private static NativeImage decodeAndScale(Path path, int maxW, int maxH) {
        if (path == null || !Files.isRegularFile(path)) return null;
        int[] dims = ScreenshotStore.readPngDimensions(path);
        if (dims[0] <= 0 || dims[1] <= 0
                || dims[0] > ScreenshotStore.MAX_SCREENSHOT_DIMENSION
                || dims[1] > ScreenshotStore.MAX_SCREENSHOT_DIMENSION) {
            return null;
        }
        NativeImage source = null;
        try (InputStream in = Files.newInputStream(path)) {
            source = NativeImage.read(in);
            int sw = source.getWidth();
            int sh = source.getHeight();
            if (sw <= 0 || sh <= 0) return null;
            if (sw <= maxW && sh <= maxH) {
                NativeImage keep = source;
                source = null;
                return keep;
            }
            double scale = Math.min(maxW / (double) sw, maxH / (double) sh);
            int dw = Math.max(1, (int) Math.round(sw * scale));
            int dh = Math.max(1, (int) Math.round(sh * scale));
            NativeImage scaled = new NativeImage(dw, dh, false);
            for (int y = 0; y < dh; y++) {
                int sy = Math.min(sh - 1, (y * sh) / dh);
                for (int x = 0; x < dw; x++) {
                    int sx = Math.min(sw - 1, (x * sw) / dw);
                    scaled.setColorArgb(x, y, source.getColorArgb(sx, sy));
                }
            }
            return scaled;
        } catch (IOException | RuntimeException ex) {
            return null;
        } finally {
            if (source != null) source.close();
        }
    }

    private static void safeDestroy(MinecraftClient client, Identifier id) {
        try {
            client.getTextureManager().destroyTexture(id);
        } catch (RuntimeException ignored) {
            // Texture may already be evicted during client shutdown.
        }
    }

    public record LoadedTexture(Identifier id, int width, int height) {}
}
