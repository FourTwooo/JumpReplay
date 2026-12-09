package com.fourtwo.hookintent.utils;

import java.util.regex.Pattern;

/** Returns the protocol token used by a packaged blocker's Android intent filter. */
public final class BlockerScheme {
    // Android also resolves custom schemes with underscores, including a leading underscore.
    private static final Pattern SCHEME = Pattern.compile("[A-Za-z_][A-Za-z0-9+._-]*");

    private BlockerScheme() {
    }

    public static String normalize(String value) {
        if (value == null) return "";
        String scheme = value.trim();
        int separator = scheme.indexOf(':');
        if (separator >= 0) scheme = scheme.substring(0, separator);
        // Android matches schemes case-sensitively, including custom protocols.
        return SCHEME.matcher(scheme).matches() ? scheme : "";
    }
}
