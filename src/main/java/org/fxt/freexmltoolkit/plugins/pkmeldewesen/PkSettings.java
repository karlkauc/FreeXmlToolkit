/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2026.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * The settings of the PK-Meldewesen extension. Like FundsXML, the plugin is always loaded and
 * its own switch ({@link #ENABLED}) decides whether it does anything, so it can offer itself
 * when a report is opened while it is off.
 */
public final class PkSettings {

    /** Master switch (default off). */
    public static final String ENABLED = "pk.enabled";
    /** Set once the "this looks like a PK report" hint was shown. */
    public static final String HINT_SHOWN = "pk.hint.shown";
    /** The taxonomy version in use (a folder name of {@link PkTaxonomy}); empty = the newest. */
    public static final String TAXONOMY_VERSION = "pk.taxonomy.version";
    /** Whether the additional plausibility checks (INT_*, not FMA rules) run (default on). */
    public static final String RULES_ADDITIONAL = "pk.rules.additional";
    /**
     * Rules the regulator does not check as specified; their findings are only info. Stored as
     * {@code ID=reason;ID=reason} ({@code \}, {@code ;} and {@code =} escaped with {@code \}).
     */
    public static final String RULES_RELAXED = "pk.rules.relaxed";
    /** Amount differences above this value are errors (EUR, default 3). */
    public static final String RULES_TOLERANCE = "pk.rules.tolerance";
    /** Amount differences above this value are warnings (EUR, default 0.99). */
    public static final String RULES_TOLERANCE_WARNING = "pk.rules.toleranceWarning";
    /** Not looked-through share of one fund in % of the VRG above which a warning is given (default 2). */
    public static final String RULES_LOOK_THROUGH_ASSET = "pk.rules.lookThroughAsset";
    /** Not looked-through share of the VRG in % above which a warning is given (default 10). */
    public static final String RULES_LOOK_THROUGH_TOTAL = "pk.rules.lookThroughTotal";

    /** Called (on the caller's thread) after the rule options were stored, e.g. to show the relaxed rules again. */
    private static final java.util.List<Runnable> RULE_OPTION_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private PkSettings() {
    }

    /** Adds a listener told after every {@link #setRuleOptions}. */
    static void addRuleOptionsListener(Runnable listener) {
        RULE_OPTION_LISTENERS.add(listener);
    }

    /** Removes a listener of {@link #addRuleOptionsListener}. */
    static void removeRuleOptionsListener(Runnable listener) {
        RULE_OPTION_LISTENERS.remove(listener);
    }

    /** @return whether the extension is switched on */
    public static boolean isEnabled() {
        return Boolean.parseBoolean(get(ENABLED, "false"));
    }

    /** Switches the extension on or off. */
    public static void setEnabled(boolean enabled) {
        set(ENABLED, Boolean.toString(enabled));
    }

    /** @return the parameters of the rule check from the settings (defaults for missing or invalid values) */
    public static PkRuleCheck.Options ruleOptions() {
        PkRuleCheck.Options d = PkRuleCheck.Options.defaults();
        return new PkRuleCheck.Options(decimal(RULES_TOLERANCE, d.tolerance()),
                decimal(RULES_TOLERANCE_WARNING, d.toleranceWarning()),
                decimal(RULES_LOOK_THROUGH_ASSET, d.lookThroughAsset()),
                decimal(RULES_LOOK_THROUGH_TOTAL, d.lookThroughTotal()),
                d.maxLookThroughRows(), Boolean.parseBoolean(get(RULES_ADDITIONAL, "true")),
                decodeRelaxed(get(RULES_RELAXED, "")));
    }

    /** Stores the parameters of the rule check. */
    public static void setRuleOptions(PkRuleCheck.Options options) {
        set(RULES_ADDITIONAL, Boolean.toString(options.additional()));
        set(RULES_TOLERANCE, options.tolerance().toPlainString());
        set(RULES_TOLERANCE_WARNING, options.toleranceWarning().toPlainString());
        set(RULES_LOOK_THROUGH_ASSET, options.lookThroughAsset().toPlainString());
        set(RULES_LOOK_THROUGH_TOTAL, options.lookThroughTotal().toPlainString());
        set(RULES_RELAXED, encodeRelaxed(options.relaxedRules()));
        RULE_OPTION_LISTENERS.forEach(Runnable::run);
    }

    /** @return the relaxed rules as one setting value (see {@link #RULES_RELAXED}) */
    static String encodeRelaxed(java.util.Map<String, String> rules) {
        StringBuilder text = new StringBuilder();
        rules.forEach((id, reason) -> {
            if (id == null || id.isBlank()) {
                return;
            }
            if (!text.isEmpty()) {
                text.append(';');
            }
            text.append(escape(id.strip()));
            if (reason != null && !reason.isBlank()) {
                text.append('=').append(escape(reason.strip()));
            }
        });
        return text.toString();
    }

    /** @return the relaxed rules of a setting value, in stored order (rule id → reason, empty when none) */
    static java.util.Map<String, String> decodeRelaxed(String value) {
        java.util.Map<String, String> rules = new java.util.LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return rules;
        }
        StringBuilder id = new StringBuilder();
        StringBuilder reason = null;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            StringBuilder target = reason != null ? reason : id;
            if (ch == '\\' && i + 1 < value.length()) {
                target.append(value.charAt(++i));
            } else if (ch == ';') {
                putRelaxed(rules, id, reason);
                id = new StringBuilder();
                reason = null;
            } else if (ch == '=' && reason == null) {
                reason = new StringBuilder();
            } else {
                target.append(ch);
            }
        }
        putRelaxed(rules, id, reason);
        return rules;
    }

    private static void putRelaxed(java.util.Map<String, String> rules, StringBuilder id, StringBuilder reason) {
        String key = id.toString().strip();
        if (!key.isEmpty()) {
            rules.putIfAbsent(key, reason == null ? "" : reason.toString().strip());
        }
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace("=", "\\=");
    }

    /** @return a non-negative decimal setting, or the fallback */
    static java.math.BigDecimal decimal(String key, java.math.BigDecimal fallback) {
        try {
            java.math.BigDecimal value = new java.math.BigDecimal(get(key, fallback.toPlainString()).strip().replace(',', '.'));
            return value.signum() < 0 ? fallback : value;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** @return a setting, or the fallback when it is unset or no settings are available (tests, CLI) */
    static String get(String key, String fallback) {
        try {
            String value = ServiceRegistry.get(PropertiesService.class).loadProperties().getProperty(key);
            return value == null || value.isBlank() ? fallback : value;
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** Stores a setting (ignored when no settings are available). */
    static void set(String key, String value) {
        try {
            ServiceRegistry.get(PropertiesService.class).set(key, value);
        } catch (Throwable t) {
            // no settings service (CLI, tests)
        }
    }
}
