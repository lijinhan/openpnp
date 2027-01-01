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

    @Test void calibrationsKeepDirectionsWarningsAndNumericFields() throws Exception {
        Properties text = new Properties();
        try (InputStreamReader reader = new InputStreamReader(getClass().getResourceAsStream(
                "/org/openpnp/translations_zh_CN.properties"), StandardCharsets.UTF_8)) {
            text.load(reader);
        }
        assertTrue(text.stringPropertyNames().stream().filter(k -> k.startsWith("Studio.Dialog.")).count() >= 141);
        assertTrue(String.format(text.getProperty("Studio.Dialog.MoveNozzle"), "N1", "CAM")
                .contains("吸嘴单元 N1 移至相机 CAM 正上方"));
        assertTrue(String.format(text.getProperty("Studio.Dialog.MoveCamera"), "CAM", "N2")
                .contains("相机 CAM 移到吸嘴单元 N2"));
        assertTrue(text.getProperty("Studio.Dialog.UnsafeZ").contains("不会先移至安全 Z 高度"));
        assertTrue(text.getProperty("Studio.Dialog.HomeFirst").contains("完成回零"));
        assertTrue(text.getProperty("Studio.Dialog.HomeAgain").contains("现在让设备回零吗"));
        assertTrue(text.getProperty("Studio.Dialog.CenterTip").contains("升降至校准高度"));
        assertEquals("正在沿径向线 1 / 2 采集校准点，第 3 步，校准高度 4 / 5",
                String.format(Locale.ROOT, text.getProperty("Studio.Dialog.CollectRadial"), 1, 2, 3, 4, 5));
        assertTrue(String.format(text.getProperty("Studio.Dialog.EstimatedZ"), "1.23 mm")
                .contains("<b>1.23 mm</b>"));
    }

    @Test void localeAndEnglishFallbackKeepOriginalCaptionsAvailable() {
        String original = "Edit Pipeline";
        String display = Translations.getStringOrDefault("Studio.UI.EditPipeline", original);
        assertEquals(Locale.SIMPLIFIED_CHINESE.equals(Locale.getDefault()) ? "编辑视觉流程" : original, display);
        assertEquals(original, Translations.getStringOrDefault("Studio.UI.MissingKey", original));
    }
}
