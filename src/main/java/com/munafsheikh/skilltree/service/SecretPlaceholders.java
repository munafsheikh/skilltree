package com.munafsheikh.skilltree.service;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Secret references inside skill files use the GitHub Actions form {@code ${{ secrets.NAME }}}. Rendering swaps in
 * the decrypted value; unknown names are left untouched and reported.
 */
public final class SecretPlaceholders {

    public static final Pattern PATTERN = Pattern.compile("\\$\\{\\{\\s*secrets\\.([A-Z][A-Z0-9_]*)\\s*}}");

    private SecretPlaceholders() {
    }

    public static Set<String> referenced(String content) {
        Set<String> names = new LinkedHashSet<>();
        if (content == null) {
            return names;
        }
        Matcher m = PATTERN.matcher(content);
        while (m.find()) {
            names.add(m.group(1));
        }
        return names;
    }

    public record Rendered(String content, Set<String> missing) {
    }

    public static Rendered render(String content, Map<String, String> values) {
        Set<String> missing = new LinkedHashSet<>();
        Matcher m = PATTERN.matcher(content == null ? "" : content);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = values.get(m.group(1));
            if (value == null) {
                missing.add(m.group(1));
                m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
            } else {
                m.appendReplacement(out, Matcher.quoteReplacement(value));
            }
        }
        m.appendTail(out);
        return new Rendered(out.toString(), missing);
    }
}
