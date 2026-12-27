package com.abysslauncher.essentials.screenshots;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ScreenshotStoreTest {

    private static byte[] minimalPngHeader(int width, int height, int extraBytes) {
        ByteBuffer buf = ByteBuffer.allocate(24 + extraBytes);
        buf.put(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        buf.putInt(13); // IHDR length
        buf.put(new byte[]{'I', 'H', 'D', 'R'});
        buf.putInt(width);
        buf.putInt(height);
        if (extraBytes > 0) buf.put(new byte[extraBytes]);
        return buf.array();
    }

    @Test
    void listsFiltersSortsAndParsesPngDimensions(@TempDir Path dir) throws Exception {
        Path a = dir.resolve("alpha.png");
        Path b = dir.resolve("bravo.png");
        Path hidden = dir.resolve(".hidden.png");
        Path txt = dir.resolve("notes.txt");
        Files.createDirectories(dir.resolve("subdir.png"));

        Files.write(a, minimalPngHeader(1920, 1080, 100));
        Files.write(b, minimalPngHeader(1280, 720, 500));
        Files.write(hidden, minimalPngHeader(640, 480, 10));
        Files.writeString(txt, "ignore me");

        Files.setLastModifiedTime(a, FileTime.fromMillis(1_000_000L));
        Files.setLastModifiedTime(b, FileTime.fromMillis(2_000_000L));

        var newest = ScreenshotStore.list(dir, Set.of("alpha.png"), "", false, ScreenshotStore.SortMode.NEWEST);
        assertEquals(2, newest.size());
        assertEquals("bravo.png", newest.get(0).fileName());
        assertEquals("alpha.png", newest.get(1).fileName());
        assertEquals("1920×1080", newest.get(1).resolutionLabel());
        assertTrue(newest.get(1).favorite());

        var oldest = ScreenshotStore.list(dir, Set.of(), "", false, ScreenshotStore.SortMode.OLDEST);
        assertEquals("alpha.png", oldest.get(0).fileName());

        var largest = ScreenshotStore.list(dir, Set.of(), "", false, ScreenshotStore.SortMode.LARGEST);
        assertEquals("bravo.png", largest.get(0).fileName());

        var favOnly = ScreenshotStore.list(dir, Set.of("alpha.png"), "", true, ScreenshotStore.SortMode.NAME);
        assertEquals(1, favOnly.size());
        assertEquals("alpha.png", favOnly.get(0).fileName());

        var searched = ScreenshotStore.list(dir, Set.of(), "BRAV", false, ScreenshotStore.SortMode.NAME);
        assertEquals(1, searched.size());
        assertEquals("bravo.png", searched.get(0).fileName());

        assertArrayEquals(new int[]{0, 0}, ScreenshotStore.readPngDimensions(txt));
    }

    @Test
    void rejectsTraversalAndUnsafeWindowsNames(@TempDir Path dir) {
        assertNull(ScreenshotStore.resolveSafe(dir, "../escape.png"));
        assertNull(ScreenshotStore.resolveSafe(dir, "sub/file.png"));
        assertNull(ScreenshotStore.resolveSafe(dir, "sub\\file.png"));
        assertNull(ScreenshotStore.resolveSafe(dir, "bad\0name.png"));
        assertNull(ScreenshotStore.resolveSafe(dir, " "));

        assertFalse(ScreenshotStore.validateRename("").valid());
        assertFalse(ScreenshotStore.validateRename("CON").valid());
        assertFalse(ScreenshotStore.validateRename("nul.png").valid());
        assertFalse(ScreenshotStore.validateRename("bad:name").valid());
        assertFalse(ScreenshotStore.validateRename("a/b").valid());
        assertFalse(ScreenshotStore.validateRename("..secret").valid());
        assertFalse(ScreenshotStore.validateRename("x".repeat(90)).valid());

        var ok = ScreenshotStore.validateRename("  Sunset Base  ");
        assertTrue(ok.valid());
        assertEquals("Sunset Base.png", ok.normalizedName());
    }

    @Test
    void renamesSafelyWithoutOverwritingAndDeletesSafely(@TempDir Path dir) throws Exception {
        Path f1 = dir.resolve("one.png");
        Path f2 = dir.resolve("two.png");
        Files.write(f1, minimalPngHeader(800, 600, 0));
        Files.write(f2, minimalPngHeader(800, 600, 0));

        // Refuse overwrite
        var clash = ScreenshotStore.rename(dir, "one.png", "two");
        assertFalse(clash.ok());
        assertTrue(Files.exists(f1));

        // Valid rename
        var renamed = ScreenshotStore.rename(dir, "one.png", "My Castle");
        assertTrue(renamed.ok());
        assertEquals("My Castle.png", renamed.fileName());
        assertFalse(Files.exists(f1));
        assertTrue(Files.exists(dir.resolve("My Castle.png")));

        // Traversal delete rejected
        assertFalse(ScreenshotStore.delete(dir, "../outside.png").ok());

        // Safe delete works
        var deleted = ScreenshotStore.delete(dir, "My Castle.png");
        assertTrue(deleted.ok());
        assertFalse(Files.exists(dir.resolve("My Castle.png")));
    }

    @Test
    void formatsSizesAndBaseNames() {
        assertEquals("512 B", ScreenshotStore.formatSize(512));
        assertEquals("2.5 KB", ScreenshotStore.formatSize(2560));
        assertEquals("1.50 MB", ScreenshotStore.formatSize(1572864));
        assertEquals("shot", ScreenshotStore.baseName("shot.PNG"));
        assertEquals("plain", ScreenshotStore.baseName("plain"));
    }

    @Test
    void readsPngDimensionsFromBytesAndRejectsMalformed() {
        byte[] ok = minimalPngHeader(512, 256, 0);
        int[] dims = ScreenshotStore.readPngDimensionsFromBytes(ok);
        assertEquals(512, dims[0]);
        assertEquals(256, dims[1]);

        byte[] bad = new byte[]{1, 2, 3, 4};
        int[] badDims = ScreenshotStore.readPngDimensionsFromBytes(bad);
        assertEquals(0, badDims[0]);
        assertEquals(0, badDims[1]);

        int[] nullDims = ScreenshotStore.readPngDimensionsFromBytes(null);
        assertEquals(0, nullDims[0]);
        assertEquals(0, nullDims[1]);
    }
}
