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

package org.fxt.freexmltoolkit.plugin;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Entries a plugin adds to the right-click menu of the Problems panel: of one problem row, or of a group row (all
 * problems of a rule, a subject, …). Asked on the JavaFX thread each time a menu opens - it must be fast.
 */
@FunctionalInterface
public interface ProblemAction {

    /**
     * @param problems the problem of the row, or every problem of the group (never empty)
     * @return the entries to add, empty when the plugin has nothing for these problems
     */
    List<Entry> entriesFor(List<Problem> problems);

    /**
     * A problem as the Problems panel shows it.
     *
     * @param source   who reported it (a validator's {@link DocumentValidator#name()}, {@code XSD}, …)
     * @param severity {@code error}, {@code warning} or {@code info}
     * @param rule     the rule code, or {@code null}
     * @param message  the message
     * @param line     1-based line, 0 when unknown
     */
    record Problem(String source, String severity, String rule, String message, int line) {
    }

    /**
     * A menu entry.
     *
     * @param id     the menu item's id (for tests), e.g. {@code pk-problem-relax}
     * @param text   the menu text
     * @param icon   a {@code bi-*} icon literal, or {@code null}
     * @param action what choosing it does
     */
    record Entry(String id, String text, String icon, Consumer<PluginUi> action) {
        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(action, "action");
            icon = icon == null ? "bi-puzzle" : icon;
        }
    }
}
