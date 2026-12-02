package com.munafsheikh.skilltree.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Validation and normalisation for user-supplied names. */
public final class Names {

    public static final Pattern SECRET_NAME = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$");
    private static final Pattern NON_SLUG = Pattern.compile("[^a-z0-9]+");

    private Names() {
    }

    /** Node names appear in MCP paths, so '/' and the dot segments are rejected. */
    public static String node(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 100) {
            throw new BadRequestException("Name must be 1-100 characters");
        }
        if (name.contains("/") || name.contains("\\") || name.equals(".") || name.equals("..")) {
            throw new BadRequestException("Name cannot contain '/' or '\\' or be '.' or '..'");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw new BadRequestException("Name cannot contain control characters");
        }
        return name;
    }

    public static String tree(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 100) {
            throw new BadRequestException("Tree name must be 1-100 characters");
        }
        return name;
    }

    public static String secret(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (!SECRET_NAME.matcher(name).matches()) {
            throw new BadRequestException(
                    "Secret names are UPPER_SNAKE_CASE: a letter, then letters, digits or '_' (max 64)");
        }
        return name;
    }

    public static String slug(String name) {
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        String slug = NON_SLUG.matcher(ascii.toLowerCase(Locale.ROOT)).replaceAll("-").replaceAll("(^-|-$)", "");
        if (slug.isEmpty()) {
            slug = "tree";
        }
        return slug.length() > 80 ? slug.substring(0, 80) : slug;
    }
}
