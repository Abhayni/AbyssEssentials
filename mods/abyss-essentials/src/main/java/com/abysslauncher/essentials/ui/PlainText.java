package com.abysslauncher.essentials.ui;

import java.util.regex.Pattern;
import net.minecraft.text.Text;

public final class PlainText {
    private static final Pattern FORMATTING_CODES = Pattern.compile("\u00A7[0-9A-FK-ORa-fk-or]");

    private PlainText() {}

    /** Strips Minecraft section-sign formatting codes and ASCII control characters from untrusted text. */
    public static String sanitize(String value) {
        if (value == null || value.isEmpty()) return "";
        String stripped = FORMATTING_CODES.matcher(value).replaceAll("");
        StringBuilder sb = new StringBuilder(stripped.length());
        for (int i = 0; i < stripped.length(); i++) {
            char c = stripped.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t') {
                sb.append(' ');
            } else if (c >= 0x20 && c != 0x7F && c != '\u00A7') {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    public static Text fromUntrusted(String value) {
        return Text.literal(sanitize(value));
    }
}
