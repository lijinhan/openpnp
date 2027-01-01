// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.model;

import java.util.IllegalFormatException;
import java.util.Locale;
import java.util.ResourceBundle;

import org.openpnp.Translations;

/**
 * A task's original text participates in the persistent OpenPnP 2.6 fingerprint.
 * Keep it separate from translated text, including nested phrases like primary/secondary.
 * Formatting takes place once, when the machine snapshot creates the issue.
 */
public final class IssueText {
    private final String original;
    private final String display;

    final String legacyKey;

    private IssueText(String original, String display) {
        this(original, display, null);
    }

    private IssueText(String original, String display, String legacyKey) {
        this.legacyKey = legacyKey;
        this.original = original;
        this.display = display;
    }

    static ResourceBundle bundle(Locale locale) {
        return ResourceBundle.getBundle("org.openpnp.translations", locale, new Translations.UTF8Control());
    }

    /** OpenPnP 2.6 stored the translated resource value as part of the issue ID. */
    public static IssueText resource(String key) {
        String display = Translations.getString(key);
        ResourceBundle root = bundle(Locale.ROOT);
        return new IssueText(root.containsKey(key) ? root.getString(key) : display, display, key);
    }

    public static IssueText literal(String value) {
        return new IssueText(value, value);
    }

    public static IssueText of(String key, String english, Object... args) {
        String pattern = Translations.getStringOrDefault("Issues." + key, english);
        Object[] originalArgs = args.clone();
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof IssueText) {
                originalArgs[i] = ((IssueText) args[i]).original();
            }
        }
        String original = format(english, originalArgs);
        try {
            return new IssueText(original, format(pattern, args));
        }
        catch (IllegalFormatException invalidTranslation) {
            // A broken translation must not prevent the rest of the issue scan.
            return literal(original);
        }
    }

    /** For text that is only displayed, such as HTML guidance, tooltips and choices. */
    public static String ui(String key, String english, Object... args) {
        return of(key, english, args).text();
    }

    private static String format(String pattern, Object[] args) {
        return args.length == 0 ? pattern : String.format(Locale.ROOT, pattern, args);
    }

    public String original() {
        return original;
    }

    public String text() {
        return display;
    }

    @Override
    public String toString() {
        return text();
    }
}
