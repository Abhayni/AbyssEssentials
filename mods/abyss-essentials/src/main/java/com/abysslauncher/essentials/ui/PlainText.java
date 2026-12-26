package com.abysslauncher.essentials.ui;

import net.minecraft.text.Text;

public final class PlainText {
    private PlainText() {}
    public static Text fromUntrusted(String value) { return Text.literal(value == null ? "" : value); }
}
