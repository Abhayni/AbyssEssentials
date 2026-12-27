package com.abysslauncher.essentials.render;

import java.util.Locale;

/**
 * Canonical player attachment anchors aligned with src/lib/abyssCosmeticsEngine.js ATTACHMENT_POINTS.
 * Offsets are in Minecraft model units (1/16 block) relative to the target PlayerEntityModel part.
 */
public enum AttachmentAnchor {
    HEAD("head", 0f, 0f, 0f, 0f, 0f, 0f, 1.0f),
    BODY("body", 0f, 0f, 0f, 0f, 0f, 0f, 1.0f),
    BACK("body", 0f, 2.0f, 2.2f, 0f, 0f, 0f, 1.0f),
    LEFT_SHOULDER("body", 5.5f, -1.0f, 0f, 0f, 0f, 0f, 0.7f),
    RIGHT_SHOULDER("body", -5.5f, -1.0f, 0f, 0f, 0f, 0f, 0.7f),
    LEFT_FOOT("leftLeg", 0f, 10.0f, 0f, 0f, 0f, 0f, 1.0f),
    RIGHT_FOOT("rightLeg", 0f, 10.0f, 0f, 0f, 0f, 0f, 1.0f),
    PET_FOLLOWER("root", 11.0f, -2.0f, -2.0f, 0f, 0f, 0f, 0.85f),
    AURA_CENTER("body", 0f, 6.0f, 0f, 0f, 0f, 0f, 1.0f);

    public final String partName;
    public final float offsetX;
    public final float offsetY;
    public final float offsetZ;
    public final float rotXDeg;
    public final float rotYDeg;
    public final float rotZDeg;
    public final float defaultScale;

    AttachmentAnchor(String partName, float offsetX, float offsetY, float offsetZ,
                     float rotXDeg, float rotYDeg, float rotZDeg, float defaultScale) {
        this.partName = partName;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.offsetZ = offsetZ;
        this.rotXDeg = rotXDeg;
        this.rotYDeg = rotYDeg;
        this.rotZDeg = rotZDeg;
        this.defaultScale = defaultScale;
    }

    public static AttachmentAnchor fromKey(String raw) {
        if (raw == null || raw.isBlank()) return BACK;
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return BACK;
        }
    }

    public static AttachmentAnchor defaultForSlot(String slot) {
        if (slot == null) return BACK;
        return switch (slot.trim().toLowerCase(Locale.ROOT)) {
            case "head", "face" -> HEAD;
            case "wings", "back", "cape" -> BACK;
            case "shoulder_pet" -> RIGHT_SHOULDER;
            case "floating_pet" -> PET_FOLLOWER;
            case "aura", "particles", "trail" -> AURA_CENTER;
            default -> BODY;
        };
    }
}
