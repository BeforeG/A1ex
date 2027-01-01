package io.a1ex.common.util;

import java.util.regex.Pattern;

public final class SecretMasker {
    private static final Pattern FIELD = Pattern.compile(
            "(?i)(\\b[\\w.-]{0,64}(?:api[-_]?key|password|passwd|secret|token|authorization|cookie)"
            + "[\"']?\\s*[:=]\\s*)(?:\"(?:\\\\.|[^\"\\\\])*+\"|'[^']*'|(?:bearer\\s+|basic\\s+)?[^\\s,;&}]+)");
    private static final Pattern TOKEN = Pattern.compile("(?i)\\b(?:sk-[\\w-]+|bearer\\s+[^\\s,;\"']+)");

    private SecretMasker() {}

    public static String mask(String value) {
        if (value == null || value.isBlank()) return "";
        if (value.length() <= 8) return "****";
        return (value.startsWith("sk-") ? "sk-" : "") + "****" + value.substring(value.length() - 4);
    }

    public static String redact(String text) {
        if (text == null) return null;
        return TOKEN.matcher(FIELD.matcher(text).replaceAll("$1****")).replaceAll("****");
    }
}
