package com.abysslauncher.essentials.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java layout calculator for {@link WorldHostingScreen}.
 * Single source of truth shared between rendering, TextFieldWidget placement,
 * mouse hit-testing, and JUnit overlap verification across desktop & Android GUI scales.
 *
 * Zero Minecraft/LWJGL/AWT imports so it can be unit-tested headlessly.
 */
public final class HostingLayout {
    public record Rect(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
        public int centerX() { return x + w / 2; }
        public int centerY() { return y + h / 2; }

        public boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }

        public boolean intersects(Rect o) {
            return x < o.right() && right() > o.x && y < o.bottom() && bottom() > o.y;
        }

        public boolean fullyInside(Rect container) {
            return x >= container.x && y >= container.y
                    && right() <= container.right() && bottom() <= container.bottom();
        }
    }

    public final int screenW, screenH;
    public final Rect modal;
    public final Rect header;
    public final Rect headerTitle;
    public final Rect statusPill;
    public final Rect folderBtn;
    public final Rect closeBtn;

    public final Rect sidebar;
    public final int tabPitch;
    public final Rect[] tabRects;
    public final Rect metaBlock;
    public final boolean showMetaStatus;
    public final boolean showMetaHost;
    public final boolean showMetaVersion;

    public final Rect contentArea;
    public final Rect noticeBar;

    // Right rail & optional left 3D character preview
    public final boolean showCharPreview;
    public final int charX, charBottomY, charScale;
    public final Rect wardrobeBtn;
    public final int railX, railStartY;

    // General tab rows (guaranteed above noticeBar)
    public final int generalRowH;
    public final int generalRowGap;
    public final Rect[] generalRows;
    public final Rect nameLabel;
    public final Rect nameInput;
    public final Rect nameTextField;
    public final Rect modeLabel;
    public final Rect modeDropdown;
    public final Rect diffLabel;
    public final Rect diffDropdown;
    public final Rect cheatsLabel;
    public final Rect cheatsToggle;
    public final Rect privacyLabel;
    public final Rect privacyDropdown;
    public final Rect generalActionFull;
    public final Rect generalActionLeft;
    public final Rect generalActionRight;

    // Members tab
    public final Rect membersHeaderRow;
    public final Rect membersHeaderLabel;
    public final Rect membersInviteBtn;
    public final Rect membersListBounds;

    // Game Rules tab
    public final int ruleRowH;
    public final int ruleRowGap;
    public final Rect[] ruleRows;
    public final Rect[] ruleLabels;
    public final Rect[] ruleToggles;

    // Connection tab (fixes legacy shareAddrField overlapping buttons!)
    public final Rect connStatusCard;
    public final Rect connAddrLabel;
    public final Rect connAddrBox;
    public final Rect connAddrField;
    public final Rect connSaveBtn;
    public final Rect connCopyBtn;
    public final Rect connStopClearBtn;
    public final Rect connExtraBtn;

    private HostingLayout(int screenW, int screenH) {
        this.screenW = screenW;
        this.screenH = screenH;

        int rightRailReserve = 34;
        int leftMarginMin = 24;
        int maxAvailW = Math.max(240, screenW - rightRailReserve - leftMarginMin);
        int modalW = Math.min(352, maxAvailW);
        int modalH = Math.min(Math.max(198, screenH - 18), 246);
        int mx = Math.max(leftMarginMin, (screenW - modalW) / 2);
        // Shift slightly left if needed so the right icon rail never overlaps the modal
        if (mx + modalW + 6 > screenW - 30) {
            mx = Math.max(8, screenW - 30 - modalW - 4);
        }
        int my = Math.max(6, (screenH - modalH) / 2);
        this.modal = new Rect(mx, my, modalW, modalH);

        // Header strip
        int headerH = 26;
        this.header = new Rect(mx + 1, my + 1, modalW - 2, headerH);
        this.closeBtn = new Rect(mx + modalW - 22, my + 6, 16, 16);
        this.folderBtn = new Rect(mx + modalW - 42, my + 6, 16, 16);
        int pillW = 48;
        this.statusPill = new Rect(folderBtn.x - pillW - 6, my + 7, pillW, 14);
        this.headerTitle = new Rect(mx + 10, my + 10, Math.max(40, statusPill.x - (mx + 10) - 6), 10);

        // Sidebar
        int sideW = Math.min(92, Math.max(76, modalW / 4));
        int sideTop = my + headerH + 2;
        int sideH = modalH - headerH - 3;
        this.sidebar = new Rect(mx + 1, sideTop, sideW, sideH);

        this.tabPitch = sideH < 180 ? 15 : 17;
        this.tabRects = new Rect[4];
        int ty = sideTop + 6;
        for (int i = 0; i < 4; i++) {
            tabRects[i] = new Rect(mx + 5, ty, sideW - 9, tabPitch - 2);
            ty += tabPitch;
        }
        int tabsBottom = ty + 4;
        int metaBot = my + modalH - 8;
        int metaAvail = metaBot - tabsBottom;
        this.showMetaVersion = metaAvail >= 66;
        this.showMetaHost = metaAvail >= 44;
        this.showMetaStatus = metaAvail >= 22;
        int metaH = showMetaVersion ? 62 : showMetaHost ? 42 : showMetaStatus ? 22 : 0;
        this.metaBlock = new Rect(mx + 8, metaBot - metaH, sideW - 14, metaH);

        // Content area & reserved bottom notice bar (zero overlap with content!)
        int cx = mx + sideW + 10;
        int cw = Math.max(120, modalW - sideW - 20);
        int cy = sideTop + 6;
        int noticeH = 12;
        int noticeY = my + modalH - noticeH - 4;
        this.noticeBar = new Rect(cx, noticeY, cw, noticeH);
        int contentBottom = noticeY - 5;
        this.contentArea = new Rect(cx, cy, cw, Math.max(96, contentBottom - cy));

        // Optional standing 3D character preview (only when generous left margin exists!)
        this.showCharPreview = mx >= 74;
        this.charX = mx / 2;
        this.charBottomY = my + modalH - 34;
        this.charScale = Math.max(20, Math.min(32, (modalH - 64) / 3));
        this.wardrobeBtn = new Rect(Math.max(4, charX - 10), my + modalH - 26, 20, 20);

        // Right icon-only vertical rail
        this.railX = screenW - 26;
        this.railStartY = Math.max(24, screenH / 2 - 58);

        // === General Tab ===
        int availG = contentArea.h;
        // 5 rows + 1 action button (20px) + gaps
        int actionH = 19;
        int maxRowTotal = availG - actionH - 6;
        int rowStep = Math.max(18, Math.min(25, maxRowTotal / 5));
        this.generalRowGap = Math.max(2, Math.min(4, rowStep >= 23 ? 3 : 2));
        this.generalRowH = rowStep - generalRowGap;
        this.generalRows = new Rect[5];
        int gy = cy;
        for (int i = 0; i < 5; i++) {
            generalRows[i] = new Rect(cx, gy, cw, generalRowH);
            gy += rowStep;
        }
        int ctrlW = Math.min(104, Math.max(76, cw * 48 / 100));
        int ctrlX = cx + cw - ctrlW - 5;
        int ctrlH = Math.max(14, generalRowH - 6);

        Rect r0 = generalRows[0];
        this.nameInput = new Rect(ctrlX, r0.y + (r0.h - ctrlH) / 2, ctrlW, ctrlH);
        this.nameTextField = new Rect(nameInput.x + 4, nameInput.y + Math.max(1, (nameInput.h - 10) / 2),
                Math.max(16, nameInput.w - 8), Math.min(12, nameInput.h - 2));
        this.nameLabel = new Rect(r0.x + 8, r0.y + (r0.h - 8) / 2, Math.max(20, nameInput.x - r0.x - 14), 10);

        Rect r1 = generalRows[1];
        this.modeDropdown = new Rect(ctrlX, r1.y + (r1.h - ctrlH) / 2, ctrlW, ctrlH);
        this.modeLabel = new Rect(r1.x + 8, r1.y + (r1.h - 8) / 2, Math.max(20, modeDropdown.x - r1.x - 14), 10);

        Rect r2 = generalRows[2];
        this.diffDropdown = new Rect(ctrlX, r2.y + (r2.h - ctrlH) / 2, ctrlW, ctrlH);
        this.diffLabel = new Rect(r2.x + 8, r2.y + (r2.h - 8) / 2, Math.max(20, diffDropdown.x - r2.x - 14), 10);

        Rect r3 = generalRows[3];
        this.cheatsToggle = new Rect(cx + cw - 30, r3.y + (r3.h - 12) / 2, 24, 12);
        this.cheatsLabel = new Rect(r3.x + 8, r3.y + (r3.h - 8) / 2, Math.max(20, cheatsToggle.x - r3.x - 14), 10);

        Rect r4 = generalRows[4];
        this.privacyDropdown = new Rect(ctrlX, r4.y + (r4.h - ctrlH) / 2, ctrlW, ctrlH);
        this.privacyLabel = new Rect(r4.x + 8, r4.y + (r4.h - 8) / 2, Math.max(20, privacyDropdown.x - r4.x - 14), 10);

        int actY = Math.min(contentBottom - actionH, gy + 4);
        this.generalActionFull = new Rect(cx, actY, cw, actionH);
        int halfW = (cw - 6) / 2;
        this.generalActionLeft = new Rect(cx, actY, halfW, actionH);
        this.generalActionRight = new Rect(cx + halfW + 6, actY, cw - halfW - 6, actionH);

        // === Members Tab ===
        this.membersHeaderRow = new Rect(cx, cy, cw, 24);
        this.membersInviteBtn = new Rect(cx + cw - 66, cy + 4, 60, 16);
        this.membersHeaderLabel = new Rect(cx + 8, cy + 8, Math.max(24, membersInviteBtn.x - (cx + 8) - 6), 10);
        this.membersListBounds = new Rect(cx, cy + 28, cw, Math.max(40, contentBottom - (cy + 28)));

        // === Game Rules Tab ===
        int ruleStep = Math.max(19, Math.min(26, availG / 5));
        this.ruleRowGap = Math.max(2, Math.min(4, ruleStep >= 24 ? 3 : 2));
        this.ruleRowH = ruleStep - ruleRowGap;
        this.ruleRows = new Rect[5];
        this.ruleLabels = new Rect[5];
        this.ruleToggles = new Rect[5];
        int ry = cy;
        for (int i = 0; i < 5; i++) {
            Rect rr = new Rect(cx, ry, cw, ruleRowH);
            Rect tg = new Rect(cx + cw - 30, ry + (ruleRowH - 12) / 2, 24, 12);
            Rect lb = new Rect(rr.x + 8, rr.y + (ruleRowH - 8) / 2, Math.max(24, tg.x - rr.x - 32), 10);
            ruleRows[i] = rr;
            ruleToggles[i] = tg;
            ruleLabels[i] = lb;
            ry += ruleStep;
        }

        // === Connection Tab (ZERO overlap: addrField sits INSIDE connAddrBox!) ===
        int cStatusH = availG >= 145 ? 36 : 30;
        this.connStatusCard = new Rect(cx, cy, cw, cStatusH);
        int cLabelY = connStatusCard.bottom() + 8;
        this.connAddrLabel = new Rect(cx + 2, cLabelY, cw - 4, 10);
        int cBoxY = connAddrLabel.bottom() + 4;
        this.connAddrBox = new Rect(cx, cBoxY, cw, 20);
        this.connAddrField = new Rect(connAddrBox.x + 6, connAddrBox.y + 5, Math.max(24, connAddrBox.w - 12), 11);

        int cBtnY = connAddrBox.bottom() + 8;
        int bw3 = (cw - 8) / 3;
        this.connSaveBtn = new Rect(cx, cBtnY, bw3, 18);
        this.connCopyBtn = new Rect(cx + bw3 + 4, cBtnY, bw3, 18);
        this.connStopClearBtn = new Rect(cx + (bw3 + 4) * 2, cBtnY, cw - (bw3 + 4) * 2, 18);

        int cExtraY = Math.min(contentBottom - 18, cBtnY + 24);
        this.connExtraBtn = new Rect(cx, cExtraY, cw, 18);
    }

    public static HostingLayout compute(int screenW, int screenH) {
        return new HostingLayout(Math.max(320, screenW), Math.max(200, screenH));
    }

    /** Returns every non-overlapping rectangle group for a given tab (used by unit tests). */
    public List<Rect> elementsForTab(String tab) {
        List<Rect> list = new ArrayList<>();
        if ("General".equals(tab)) {
            list.add(nameLabel);
            list.add(nameInput);
            list.add(modeLabel);
            list.add(modeDropdown);
            list.add(diffLabel);
            list.add(diffDropdown);
            list.add(cheatsLabel);
            list.add(cheatsToggle);
            list.add(privacyLabel);
            list.add(privacyDropdown);
            list.add(generalActionLeft);
            list.add(generalActionRight);
            list.add(noticeBar);
        } else if ("Members".equals(tab)) {
            list.add(membersHeaderLabel);
            list.add(membersInviteBtn);
            list.add(membersListBounds);
            list.add(noticeBar);
        } else if ("Game Rules".equals(tab)) {
            for (int i = 0; i < 5; i++) {
                list.add(ruleLabels[i]);
                list.add(ruleToggles[i]);
            }
            list.add(noticeBar);
        } else {
            list.add(connStatusCard);
            list.add(connAddrLabel);
            list.add(connAddrBox);
            list.add(connSaveBtn);
            list.add(connCopyBtn);
            list.add(connStopClearBtn);
            list.add(connExtraBtn);
            list.add(noticeBar);
        }
        return list;
    }
}
