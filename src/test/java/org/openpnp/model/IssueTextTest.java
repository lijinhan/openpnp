// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.ResourceBundle;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.openpnp.Translations;
import org.openpnp.model.Solutions.Issue;
import org.openpnp.model.Solutions.PlainIssue;
import org.openpnp.model.Solutions.Severity;
import org.openpnp.model.Solutions.State;
import org.openpnp.model.Solutions.Subject;

/** No machine initialization, controller communication or browser actions. */
class IssueTextTest {
    private static final String TITLE = "Nozzle %s offsets for the %s fiducial.";
    private static final String ACTION = "Move the nozzle %s to the %s calibration fiducial and capture its offsets.";
    private static final String TITLE_KEY = "Vision.NozzleOffsets.Issue";
    private static final String ACTION_KEY = "Vision.NozzleOffsets.Solution";
    private static final Subject SUBJECT = new Subject() {
        @Override
        public String getSubjectText() {
            return "ReferenceNozzle N1";
        }
    };

    private static Issue localized(String nozzle, boolean primary) {
        IssueText qualifier = primary ? IssueText.of("Vision.Main", "primary")
                : IssueText.of("Vision.Second", "secondary");
        return new Issue(SUBJECT, IssueText.of(TITLE_KEY, TITLE, nozzle, qualifier),
                IssueText.of(ACTION_KEY, ACTION, nozzle, qualifier), Severity.Fundamental, null) {};
    }

    private static Issue legacy(String nozzle, String qualifier) {
        return new PlainIssue(SUBJECT, "Nozzle " + nozzle + " offsets for the " + qualifier + " fiducial.",
                "Move the nozzle " + nozzle + " to the " + qualifier + " calibration fiducial and capture its offsets.",
                Severity.Fundamental, null);
    }

    @Test
    void languageDoesNotMergeNozzlesOrCalibrationTargets() {
        Issue primary = localized("N1", true);
        Issue secondary = localized("N1", false);
        Issue other = localized("N2", true);
        assertEquals(legacy("N1", "primary").getFingerprint(), primary.getFingerprint());
        assertEquals(legacy("N1", "secondary").getFingerprint(), secondary.getFingerprint());
        assertEquals(legacy("N2", "primary").getFingerprint(), other.getFingerprint());
        assertNotEquals(primary.getFingerprint(), secondary.getFingerprint());
        assertNotEquals(primary.getFingerprint(), other.getFingerprint());
        assertEquals(State.Open, primary.getState());
        assertEquals(State.Dismissed, new PlainIssue(SUBJECT, IssueText.literal("Info"),
                IssueText.literal(""), Severity.Information, null).getState());
    }

    @Test
    void savedDecisionsSurviveRescansInEitherDirection() {
        Solutions model = new Solutions();
        Issue oldPrimary = legacy("N1", "primary");
        Issue oldSecondary = legacy("N1", "secondary");
        model.setSolutionsIssueSolved(oldPrimary, true);
        model.setSolutionsIssueDismissed(oldSecondary, true);
        assertTrue(model.isSolutionsIssueSolved(localized("N1", true)));
        assertTrue(model.isSolutionsIssueDismissed(localized("N1", false)));
        assertFalse(model.isSolutionsIssueSolved(localized("N1", false)));
        assertFalse(model.isSolutionsIssueDismissed(localized("N2", true)));
        model.setSolutionsIssueDismissed(localized("N1", true), true);
        assertFalse(model.isSolutionsIssueSolved(oldPrimary));
        assertTrue(model.isSolutionsIssueDismissed(oldPrimary));
        model.setSolutionsIssueSolved(localized("N1", false), true);
        assertFalse(model.isSolutionsIssueDismissed(oldSecondary));
        assertTrue(model.isSolutionsIssueSolved(oldSecondary));
    }

    @Test
    void tableAndTooltipsDisplayTheLocalizedFields() {
        Issue row = localized("N1", false);
        Solutions model = new Solutions() {
            @Override
            public Issue getIssue(int index) {
                return row;
            }
        };
        boolean chinese = "次级".equals(Translations.getStringOrDefault("Issues.Vision.Second", "secondary"));
        String title = chinese ? "测量吸嘴 N1 相对于次级校准基准点的偏移量。" : legacy("N1", "secondary").getIssue();
        String action = chinese ? "将吸嘴 N1 移至次级校准基准点，记录吸嘴偏移量。" : legacy("N1", "secondary").getSolution();
        assertEquals(title, model.getValueAt(0, 2));
        assertEquals(action, model.getValueAt(0, 3));
        assertEquals(title, model.getToolTipAt(0, 2));
        assertEquals(action, model.getToolTipAt(0, 3));
    }

    @Test
    void missingOrIncompatibleTemplatesKeepUsableText() {
        String name = "N%1$s $2 {X} 中文";
        assertEquals("Nozzle " + name, IssueText.ui("Test.MissingKey", "Nozzle %s", name));
        assertEquals("100% OK", IssueText.ui("Test.MissingKey", "100% OK"));
        // The actual Chinese template needs two arguments. A missing second value
        // must fall back to this one-argument English template without throwing.
        assertEquals("Fallback " + name, IssueText.ui(TITLE_KEY, "Fallback %s", name));
        IssueText nested = IssueText.of(TITLE_KEY, TITLE, name, IssueText.of("Vision.Main", "primary"));
        assertEquals("Nozzle " + name + " offsets for the primary fiducial.", nested.original());
        assertTrue(nested.text().contains(name));
        assertEquals(nested.text(), nested.toString());
    }

    /** Read each real bundle independently of the host language and cached UI locale. */
    private ResourceBundle resources(Locale locale) {
        return ResourceBundle.getBundle("org.openpnp.translations", locale, new Translations.UTF8Control() {
            @Override
            public Locale getFallbackLocale(String baseName, Locale requested) {
                return null;
            }
        });
    }

    @Test
    void bothLanguageResourcesKeepTheNozzleAndTarget() {
        for (Locale locale : new Locale[] {Locale.SIMPLIFIED_CHINESE, Locale.US}) {
            ResourceBundle bundle = resources(locale);
            boolean chinese = Locale.SIMPLIFIED_CHINESE.equals(locale);
            for (boolean main : new boolean[] {true, false}) {
                String qualifierKey = main ? "Issues.Vision.Main" : "Issues.Vision.Second";
                String original = main ? "primary" : "secondary";
                String qualifier = bundle.containsKey(qualifierKey) ? bundle.getString(qualifierKey) : original;
                String key = "Issues." + TITLE_KEY;
                String format = bundle.containsKey(key) ? bundle.getString(key) : TITLE;
                String expected = chinese ? "测量吸嘴 N1 相对于" + (main ? "主" : "次级") + "校准基准点的偏移量。"
                        : legacy("N1", original).getIssue();
                assertEquals(expected, String.format(Locale.ROOT, format, "N1", qualifier));
            }
        }
    }

    @Test
    void chineseFormatsRenderAllArgumentsAndEscapedPercents() {
        ResourceBundle bundle = resources(Locale.SIMPLIFIED_CHINESE);
        Pattern placeholder = Pattern.compile("%(?:(\\d+)\\$)?s|%%");
        int checked = 0;
        for (String key : bundle.keySet()) {
            if (!key.startsWith("Issues.")) {
                continue;
            }
            String format = bundle.getString(key);
            assertFalse(format.isBlank(), key);
            Matcher matcher = placeholder.matcher(format);
            int implicit = 0;
            int highest = 0;
            while (matcher.find()) {
                if (!"%%".equals(matcher.group())) {
                    int index = matcher.group(1) == null ? ++implicit : Integer.parseInt(matcher.group(1));
                    highest = Math.max(highest, index);
                }
            }
            if (highest > 0) {
                String[] arguments = new String[highest];
                for (int i = 0; i < arguments.length; i++) {
                    arguments[i] = "[value:" + i + "%]";
                }
                String display = String.format(Locale.ROOT, format, (Object[]) arguments);
                for (String argument : arguments) {
                    assertTrue(display.contains(argument), key);
                }
                checked++;
            }
        }
        assertTrue(checked > 0);
        String speed = bundle.getString("Issues.Calibration.Backlash.SpeedError");
        assertTrue(String.format(Locale.ROOT, speed, 30, 40).contains("30%"));
    }

    @Test
    void everyBaseResourceHasAnExplicitChineseTranslation() throws Exception {
        java.util.Properties en = new java.util.Properties();
        java.util.Properties zh = new java.util.Properties();
        try (java.io.InputStream english = getClass().getResourceAsStream("/org/openpnp/translations.properties");
                java.io.InputStream chinese = getClass().getResourceAsStream("/org/openpnp/translations_zh_CN.properties")) {
            en.load(new java.io.InputStreamReader(english, java.nio.charset.StandardCharsets.UTF_8));
            zh.load(new java.io.InputStreamReader(chinese, java.nio.charset.StandardCharsets.UTF_8));
        }
        java.util.Set<String> missing = new java.util.TreeSet<>(en.stringPropertyNames());
        missing.removeAll(zh.stringPropertyNames());
        assertTrue(missing.isEmpty(), missing::toString);
        assertEquals("回零", zh.getProperty("MachineControls.Action.Home"));
    }

    @Test
    void oldTranslatedMilestoneAndCameraStatesSurviveLanguageSwitch() {
        ResourceBundle chinese = IssueText.bundle(Locale.SIMPLIFIED_CHINESE);
        for (Solutions.Milestone stage : Solutions.Milestone.values()) {
            Solutions model = new Solutions();
            Issue issue = new Issue(stage, "stage", "description", Severity.Fundamental, null) {};
            model.migrateDismissedSolutions(new java.util.HashSet<>(java.util.List.of(
                    Issue.milestoneFingerprint(stage, chinese))));
            assertTrue(model.isSolutionsIssueDismissed(issue));
            model.setSolutionsIssueSolved(issue, true);
            assertTrue(model.isSolutionsIssueSolved(issue));
            assertFalse(model.isSolutionsIssueDismissed(issue));
            model.setSolutionsIssueSolved(issue, false);
            assertFalse(model.isSolutionsIssueSolved(issue));
        }
        Issue legacy = new PlainIssue(SUBJECT, chinese.getString("CameraSolutions.Connect.Issue"),
                chinese.getString("CameraSolutions.Connect.Solution"), Severity.Fundamental, null);
        Issue current = new PlainIssue(SUBJECT, IssueText.resource("CameraSolutions.Connect.Issue"),
                IssueText.resource("CameraSolutions.Connect.Solution"), Severity.Fundamental, null);
        Solutions model = new Solutions();
        model.setSolutionsIssueSolved(legacy, true);
        assertTrue(model.isSolutionsIssueSolved(current));
        model.setSolutionsIssueSolved(current, false);
        assertFalse(model.isSolutionsIssueSolved(legacy));
    }

    @Test
    void subjectAndFeedLabelsKeepMachineNamesAndEnumValues() {
        String user = " CN-01 ReferenceHead 机头 %s";
        assertEquals("Plugin" + user, Translations.displayType("Plugin", "Plugin" + user));
        assertEquals("ReferenceHeadrest", Translations.displayType("ReferenceHead", "ReferenceHeadrest"));
        boolean zh = "次级".equals(Translations.getStringOrDefault("Issues.Vision.Second", "secondary"));
        assertEquals((zh ? "机头" : "ReferenceHead") + user,
                Translations.displayType("ReferenceHead", "ReferenceHead" + user));
        Solutions.Milestone stage = Solutions.Milestone.Welcome;
        assertEquals("Milestone " + stage.getName(), stage.getSubjectText());
        assertEquals((zh ? "阶段 " : "Milestone ") + stage.getName(), stage.getSubjectDisplayText());
        org.openpnp.machine.reference.ReferenceFeeder.FeedOptions option =
                org.openpnp.machine.reference.ReferenceFeeder.FeedOptions.SkipNext;
        assertEquals(zh ? "跳过下次供料" : "Skip next feed", Translations.displayOption(option));
        assertEquals("SkipNext", option.name());
        assertEquals("Skip next feed", option.toString());
        assertEquals(zh ? "普通" : "Normal", Translations.displayOption(org.openpnp.spi.Feeder.Priority.Normal));
    }
}
