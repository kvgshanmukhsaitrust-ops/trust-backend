package com.trustplatform.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class HtmlSanitizerTest {

    @Test
    void keepsHarmlessCharactersReadable() {
        assertEquals("10+ camps, a=b, me@example.com", HtmlSanitizer.sanitize("10+ camps, a=b, me@example.com"));
    }

    @Test
    void stillRemovesScripts() {
        String out = HtmlSanitizer.sanitize("<img src=\"https://x.test/a.png\" onerror=\"alert(1)\"><script>alert(1)</script>&lt;b onclick=x&gt;");
        assertFalse(out.contains("onerror"));
        assertFalse(out.contains("<script"));
        assertFalse(out.contains("<b onclick"));
    }
}
