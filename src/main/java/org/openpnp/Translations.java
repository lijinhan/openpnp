package org.openpnp;

import java.io.*;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class Translations {
    private static final String BUNDLE_NAME = "org.openpnp.translations"; //$NON-NLS-1$

    private static final ResourceBundle RESOURCE_BUNDLE = ResourceBundle.getBundle(BUNDLE_NAME, new UTF8Control());

    private Translations() {
    }

    public static String getString(String key) {
        try {
            return RESOURCE_BUNDLE.getString(key);
        } catch (MissingResourceException e) {
            return '!' + key + '!';
        }
    }

    /** For inline source strings that may not yet have a translation. */
    public static String getStringOrDefault(String key, String fallback) {
        return RESOURCE_BUNDLE.containsKey(key) ? RESOURCE_BUNDLE.getString(key) : fallback;
    }

    /** Translate only a built-in class prefix. Device names and persistent identifiers stay intact. */
    public static String displayType(String type, String original) {
        if (original == null || !(original.equals(type) || original.startsWith(type + " "))) {
            return original;
        }
        return getStringOrDefault("DisplayType." + type, type) + original.substring(type.length());
    }

    public static String displayOption(Enum<?> value) {
        return getStringOrDefault("DisplayOption." + value.getDeclaringClass().getSimpleName()
                + "." + value.name(), value.toString());
    }

    public static class UTF8Control extends ResourceBundle.Control {
        public ResourceBundle newBundle
                (String baseName, Locale locale, String format, ClassLoader loader, boolean reload)
                throws IOException {
            String bundleName = toBundleName(baseName, locale);
            String resourceName = toResourceName(bundleName, "properties");
            ResourceBundle bundle = null;
            InputStream stream = null;
            if (reload) {
                URL url = loader.getResource(resourceName);
                if (url != null) {
                    URLConnection connection = url.openConnection();
                    if (connection != null) {
                        connection.setUseCaches(false);
                        stream = connection.getInputStream();
                    }
                }
            } else {
                stream = loader.getResourceAsStream(resourceName);
            }
            if (stream != null) {
                try {
                    bundle = new PropertyResourceBundle(new InputStreamReader(stream, StandardCharsets.UTF_8));
                } finally {
                    stream.close();
                }
            }
            return bundle;
        }
    }
}
