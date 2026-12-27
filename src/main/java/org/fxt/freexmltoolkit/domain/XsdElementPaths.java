package org.fxt.freexmltoolkit.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the declaration behind a path of an XML document by walking the schema from a root, one step at a time. The
 * keys of the element map also hold compositor segments ({@code SEQUENCE_3}), which a document path does not have.
 */
public final class XsdElementPaths {

    /** Bounds the search of a path that is not in the schema when several names repeat on its way. */
    private static final int MAX_ATTEMPTS = 1_000;

    private XsdElementPaths() {
    }

    /**
     * @param data  the schema
     * @param steps local element names from the document root
     * @return the declaration at exactly that path, or {@code null}
     */
    public static XsdExtendedElement find(XsdDocumentationData data, List<String> steps) {
        return steps.isEmpty() ? null
                : walk(data, data.getExtendedXsdElementMap().get("/" + steps.getFirst()), steps, 1);
    }

    /**
     * Like {@link #find}, but for a path that leaves the schema on its way (a fragment, an unknown parent, a member of
     * a substitution group, content of a wildcard): the longest end of the path that starts at any declaration counts.
     *
     * @param data  a schema expanded on demand
     * @param steps local element names from the document root
     * @return the best match, or {@code null} when no element of the last name is declared
     */
    public static XsdExtendedElement findClosest(XsdDocumentationData data, List<String> steps) {
        XsdExtendedElement exact = find(data, steps);
        for (int start = 0; exact == null && start < steps.size(); start++) {
            for (XsdExtendedElement declaration : data.declarationsNamed(steps.get(start))) {
                exact = walk(data, declaration, steps, start + 1);
                if (exact != null) {
                    break;
                }
            }
        }
        return exact;
    }

    private static XsdExtendedElement walk(XsdDocumentationData data, XsdExtendedElement from, List<String> steps,
                                           int next) {
        return from == null ? null : walk(data, from, steps, next, new int[]{MAX_ATTEMPTS});
    }

    /** One name can stand for several particles (a branch of a choice, a restated base element): each is tried. */
    private static XsdExtendedElement walk(XsdDocumentationData data, XsdExtendedElement from, List<String> steps,
                                           int next, int[] attempts) {
        if (next == steps.size()) {
            return from;
        }
        List<XsdExtendedElement> candidates = new ArrayList<>(1);
        collectChildren(from, data.getExtendedXsdElementMap(), steps.get(next), candidates, new HashSet<>());
        for (XsdExtendedElement candidate : candidates) {
            XsdExtendedElement found = attempts[0]-- > 0 ? walk(data, candidate, steps, next + 1, attempts) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static void collectChildren(XsdExtendedElement parent, Map<String, XsdExtendedElement> map, String name,
                                        List<XsdExtendedElement> out, Set<String> visited) {
        for (String key : parent.getChildren()) {
            String segment = localName(key);
            XsdExtendedElement child = segment.startsWith("@") || !visited.add(key) ? null : map.get(key);
            if (child == null) {
                continue;
            }
            if (isCompositor(segment)) {
                collectChildren(child, map, name, out, visited);
            } else if (name.equals(segment)) {
                out.add(child);
            }
        }
    }

    /** The last segment of a map key without prefix and position ({@code …/cac:Party[2]} is {@code Party}). */
    private static String localName(String key) {
        String segment = key.substring(key.lastIndexOf('/') + 1);
        int position = segment.indexOf('[');
        if (position > 0) {
            segment = segment.substring(0, position);
        }
        return segment.startsWith("@") ? segment : segment.substring(segment.indexOf(':') + 1);
    }

    private static boolean isCompositor(String segment) {
        int end = segment.lastIndexOf('_');
        return end > 0 && switch (segment.substring(0, end)) {
            case "SEQUENCE", "CHOICE", "ALL" -> segment.substring(end + 1).chars().allMatch(Character::isDigit);
            default -> false;
        };
    }
}
