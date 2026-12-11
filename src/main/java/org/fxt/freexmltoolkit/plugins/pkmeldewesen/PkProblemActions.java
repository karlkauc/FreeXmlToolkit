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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.plugin.ProblemAction;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * The PK entries of the Problems panel's menus: on a finding of an FMA rule (or a group of findings of one rule),
 * "Mark as Not Checked by the Regulator…" puts the rule on the list of {@link PkRuleCheck.Options#relaxedRules}
 * (asking for a reason); on a rule already there, "Check as Specified Again" takes it off. Both check the active
 * report again.
 */
final class PkProblemActions implements ProblemAction {

    /** Asks for the reason (the rule's code as argument); empty = cancelled. Tests replace it. */
    static Function<String, Optional<String>> reasonAsker = PkProblemActions::askReason;

    @Override
    public List<Entry> entriesFor(List<Problem> problems) {
        if (!PkSettings.isEnabled()) {
            return List.of();
        }
        PkRuleCatalog.Rule rule = ruleOf(problems, PkRuleCatalog.active());
        if (rule == null) {
            return List.of();
        }
        if (PkSettings.ruleOptions().relaxedRules().containsKey(rule.id())) {
            return List.of(new Entry("pk-problem-unrelax", I18n.t("PkProblemActions.unrelax", rule.code()),
                    "bi-shield-check", ui -> unrelax(ui, rule)));
        }
        return List.of(new Entry("pk-problem-relax", I18n.t("PkProblemActions.relax", rule.code()),
                "bi-shield-slash", ui -> relax(ui, rule)));
    }

    /**
     * @return the FMA rule all problems are findings of, or {@code null} when they are not all PK findings of one rule
     *         or the rule is an additional check (INT_*: no FMA rule, switched off as a whole)
     */
    static PkRuleCatalog.Rule ruleOf(List<Problem> problems, PkRuleCatalog catalog) {
        String code = null;
        for (Problem problem : problems) {
            if (!PkRuleValidator.NAME.equals(problem.source()) || problem.rule() == null || problem.rule().isBlank()) {
                return null;
            }
            if (code == null) {
                code = problem.rule();
            } else if (!code.equals(problem.rule())) {
                return null;
            }
        }
        if (code == null) {
            return null;
        }
        PkRuleCatalog.Rule rule = catalog.rule(code);
        if (rule == null) {
            String wanted = code;
            rule = catalog.rules().stream().filter(r -> r.code().equals(wanted)).findFirst().orElse(null);
        }
        return rule == null || rule.additional() ? null : rule;
    }

    private static void relax(PluginUi ui, PkRuleCatalog.Rule rule) {
        reasonAsker.apply(rule.code()).ifPresent(reason -> {
            Map<String, String> rules = new LinkedHashMap<>(PkSettings.ruleOptions().relaxedRules());
            rules.put(rule.id(), reason.strip());
            store(ui, rules);
        });
    }

    private static void unrelax(PluginUi ui, PkRuleCatalog.Rule rule) {
        Map<String, String> rules = new LinkedHashMap<>(PkSettings.ruleOptions().relaxedRules());
        rules.remove(rule.id());
        store(ui, rules);
    }

    private static void store(PluginUi ui, Map<String, String> rules) {
        PkSettings.setRuleOptions(PkSettings.ruleOptions().withRelaxedRules(rules));
        if (ui != null && ui.editorHost() != null) {
            ui.editorHost().runValidation();
        }
    }

    private static Optional<String> askReason(String code) {
        var dialog = DialogHelper.createTextInputDialog(I18n.t("PkRelaxedRulesDialog.title"),
                I18n.t("PkProblemActions.reason-header", code), I18n.t("PkProblemActions.reason-label"), "");
        return dialog.showAndWait();
    }
}
