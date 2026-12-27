package com.abysslauncher.essentials.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PlainTextTest {
    @Test
    void stripsSectionFormattingAndControlCharacters() {
        assertEquals("Hello World", PlainText.sanitize("\u00A7c\u00A7lHello\n\u00A7aWorld\u0007"));
        assertEquals("Clean Name", PlainText.sanitize("Clean\tName\r"));
        assertEquals("", PlainText.sanitize(null));
        assertEquals("", PlainText.sanitize(""));
        assertEquals("NoStray", PlainText.sanitize("No\u00A7Stray"));
    }
}
