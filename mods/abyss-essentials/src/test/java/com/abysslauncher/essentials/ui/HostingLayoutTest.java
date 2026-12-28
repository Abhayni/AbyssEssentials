package com.abysslauncher.essentials.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies ZERO text, input, button, sidebar, header, or notice-bar overlaps
 * inside WorldHostingScreen across desktop & Android Java launcher scaled resolutions.
 */
final class HostingLayoutTest {
    private static final int[][] RESOLUTIONS = {
            {427, 240},  // 854x480 GUI scale 2 / small Android landscape
            {480, 270},  // 960x540 GUI scale 2 / 1080p GUI scale 4
            {540, 300},
            {640, 360},  // 1280x720 GUI scale 2
            {854, 480},
            {1280, 720},
            {1920, 1080}
    };

    private static final String[] TABS = {"General", "Members", "Game Rules", "Connection"};

    @Test
    void noElementsOverlapAcrossAnyTabOrResolution() {
        for (int[] res : RESOLUTIONS) {
            int w = res[0], h = res[1];
            HostingLayout L = HostingLayout.compute(w, h);
            String ctx = w + "x" + h;

            // Header elements must never collide
            assertFalse(L.headerTitle.intersects(L.statusPill), "headerTitle vs statusPill @ " + ctx);
            assertFalse(L.statusPill.intersects(L.folderBtn), "statusPill vs folderBtn @ " + ctx);
            assertFalse(L.folderBtn.intersects(L.closeBtn), "folderBtn vs closeBtn @ " + ctx);
            assertTrue(L.closeBtn.fullyInside(L.modal), "closeBtn outside modal @ " + ctx);

            // Sidebar tabs must not collide with each other or metadata block
            for (int i = 0; i < L.tabRects.length; i++) {
                assertTrue(L.tabRects[i].fullyInside(L.sidebar), "tab " + i + " outside sidebar @ " + ctx);
                for (int j = i + 1; j < L.tabRects.length; j++) {
                    assertFalse(L.tabRects[i].intersects(L.tabRects[j]), "tab " + i + " vs " + j + " @ " + ctx);
                }
                if (L.metaBlock.h() > 0) {
                    assertFalse(L.tabRects[i].intersects(L.metaBlock), "tab " + i + " vs metaBlock @ " + ctx);
                }
            }

            // TextFieldWidgets must be strictly contained inside their drawn input boxes!
            assertTrue(L.nameTextField.fullyInside(L.nameInput), "nameTextField outside nameInput @ " + ctx);
            assertTrue(L.connAddrField.fullyInside(L.connAddrBox), "connAddrField outside connAddrBox @ " + ctx);

            // Right rail must not intersect the modal
            assertTrue(L.modal.right() < L.railX, "modal overlaps right rail @ " + ctx);

            // Character preview must only appear when left margin fits cleanly
            if (L.showCharPreview) {
                assertTrue(L.charX + 20 < L.modal.x() + 18, "char preview too close to modal @ " + ctx);
                assertTrue(L.wardrobeBtn.bottom() <= L.screenH, "wardrobeBtn clipped @ " + ctx);
            }

            // Every tab's labels, inputs, dropdowns, toggles, buttons, and notice bar must have ZERO overlaps
            for (String tab : TABS) {
                List<HostingLayout.Rect> elems = L.elementsForTab(tab);
                for (int i = 0; i < elems.size(); i++) {
                    HostingLayout.Rect a = elems.get(i);
                    assertTrue(a.fullyInside(L.modal), tab + " elem " + i + " outside modal @ " + ctx + " rect=" + a);
                    for (int j = i + 1; j < elems.size(); j++) {
                        HostingLayout.Rect b = elems.get(j);
                        assertFalse(a.intersects(b),
                                tab + " overlap @ " + ctx + ": " + a + " vs " + b);
                    }
                }
            }
        }
    }
}
