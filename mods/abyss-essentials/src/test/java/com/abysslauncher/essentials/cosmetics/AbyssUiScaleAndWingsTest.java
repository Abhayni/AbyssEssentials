package com.abysslauncher.essentials.cosmetics;

import static org.junit.jupiter.api.Assertions.*;

import com.abysslauncher.essentials.ui.AbyssUiScale;
import org.junit.jupiter.api.Test;

final class AbyssUiScaleAndWingsTest {

    @Test
    void all24AbyssWingsHaveValid3LayerAnimatedFlipbooks() {
        int wingCount = 0;
        for (var def : CosmeticsCatalog.ITEMS) {
            if (!"wings".equals(def.slot())) continue;
            wingCount++;
            assertTrue(AbyssWingsAnimatedRenderer.hasStyle(def.id()),
                    "Missing animated wing FX style for " + def.id());
            var st = AbyssWingsAnimatedRenderer.styleFor(def.id());
            assertNotNull(AbyssWingsAnimatedRenderer.class.getResourceAsStream(AbyssWingsAnimatedRenderer.resourcePathFor(st.ringTex())),
                    "Missing wing inner ring flipbook: " + st.ringTex());
            assertNotNull(AbyssWingsAnimatedRenderer.class.getResourceAsStream(AbyssWingsAnimatedRenderer.resourcePathFor(st.outerRingTex())),
                    "Missing wing outer ring flipbook: " + st.outerRingTex());
            assertNotNull(AbyssWingsAnimatedRenderer.class.getResourceAsStream(AbyssWingsAnimatedRenderer.resourcePathFor(st.auraTex())),
                    "Missing wing aura flipbook: " + st.auraTex());
            assertTrue(st.ringRadiusBlocks() >= 0.5f && st.ringRadiusBlocks() <= 1.2f);
        }
        assertEquals(24, wingCount, "Expected exactly 24 Abyss wings upgraded with 3-layer animated halos");
    }

    @Test
    void uiScaleRespondsAcrossGuiScales1Through4AndAndroid() {
        int[][] viewports = {
                {1280, 720}, // GUI Scale 1 (1080p-ish)
                {640, 360},  // GUI Scale 2 (standard desktop)
                {427, 240},  // GUI Scale 3 (compact desktop / tablet)
                {320, 180},  // GUI Scale 4 (small Android phone / tiny window)
        };
        for (int[] vp : viewports) {
            int sw = vp[0], sh = vp[1];
            int pad = AbyssUiScale.outerPad(sw, sh);
            assertTrue(pad >= 3 && pad <= 8);
            int mw = AbyssUiScale.modalWidth(sw, 340, AbyssUiScale.isCompact(sw, sh) ? 16 : 84);
            int mh = AbyssUiScale.modalHeight(sh, 244, 18);
            assertTrue(mw <= sw - 8, "modalW overflowed at " + sw + "x" + sh + ": " + mw);
            assertTrue(mh <= sh - 8, "modalH overflowed at " + sw + "x" + sh + ": " + mh);
            int sideW = AbyssUiScale.sidebarWidth(mw, 64, 88);
            assertTrue(sideW < mw - 80, "sidebar too wide at " + sw + "x" + sh);
        }
        assertEquals(3, AbyssUiScale.studioColumns(240));
        assertEquals(2, AbyssUiScale.studioColumns(150));
        assertEquals(1, AbyssUiScale.studioColumns(90));
    }

    @Test
    void playerScaleClampsAndScalesCleanly() {
        assertEquals(0.75f, AbyssUiScale.clampPlayerScale(0.1f), 0.001f);
        assertEquals(2.00f, AbyssUiScale.clampPlayerScale(9.5f), 0.001f);
        assertEquals(1.25f, AbyssUiScale.clampPlayerScale(Float.NaN), 0.001f);
        assertEquals(1.50f, AbyssUiScale.clampPlayerScale(1.50f), 0.001f);
        assertEquals(30, AbyssUiScale.playerScale(20, 1.50f));
        assertEquals(15, AbyssUiScale.playerScale(20, 0.75f));
        assertEquals(76, AbyssUiScale.playerScale(50, 2.00f));
    }
}
