// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.model;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.openpnp.Translations;

class StudioTranslationTest {
    @Test void captionsAndInstructionsArePresentWithIntactMarkup() throws Exception {
        Properties text = new Properties();
        try (InputStreamReader reader = new InputStreamReader(getClass().getResourceAsStream(
                "/org/openpnp/translations_zh_CN.properties"), StandardCharsets.UTF_8)) {
            text.load(reader);
        }
        int count = 0;
        for (String key : text.stringPropertyNames()) {
            if (!key.startsWith("Studio.UI.")) {
                continue;
            }
            count++;
            String value = text.getProperty(key);
            assertTrue(value.codePoints().anyMatch(c -> Character.UnicodeScript.of(c)
                    == Character.UnicodeScript.HAN), key);
            if (value.startsWith("<html>")) {
                assertTrue(value.endsWith("</html>"), key);
            }
        }
        assertTrue(count >= 610);
        assertEquals("错料后停止", text.getProperty("Studio.UI.StopAfterWrongPart"));
        assertEquals("将选中吸嘴移至相机位置", text.getProperty("Studio.UI.MoveSelectedNozzleToCamera"));
        assertEquals("请输入尺寸（毫米）", String.format(text.getProperty("Studio.UI.SizeInUnits"), "毫米"));
        assertNotEquals(text.getProperty("Studio.UI.DeleteNozzle"), text.getProperty("Studio.UI.DeleteNozzleTip"));
    }

    @Test void localeAndEnglishFallbackKeepOriginalCaptionsAvailable() {
        String original = "Edit Pipeline";
        String display = Translations.getStringOrDefault("Studio.UI.EditPipeline", original);
        assertEquals(Locale.SIMPLIFIED_CHINESE.equals(Locale.getDefault()) ? "编辑视觉流程" : original, display);
        assertEquals(original, Translations.getStringOrDefault("Studio.UI.MissingKey", original));
    }
}
