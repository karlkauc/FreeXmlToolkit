package org.fxt.freexmltoolkit.service.ai.tool;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.fxt.freexmltoolkit.controls.shell.schema.XsdInstanceLocator;
import org.fxt.freexmltoolkit.service.ai.context.SchemaCache;
import org.fxt.freexmltoolkit.service.ai.context.SchemaSlice;

import com.google.gson.JsonObject;

/** {@code schema_describe}: what an XSD declares for one place in an instance document. */
public final class SchemaDescribeTool implements AiTool {

    private static final Set<String> ARGUMENTS = Set.of("xsd_path", "instance_path", "attribute");
    private static final int MAX_SIMILAR = 10;
    /** Most similar paths located to tell their declarations apart. */
    private static final int MAX_LOCATED = 200;

    @Override
    public String name() {
        return "schema_describe";
    }

    @Override
    public String description() {
        return "Describe what an XSD declares for one place in an instance document, given as a path of element names "
                + "from the root (/Order/Item/Price; prefixes and [n] are ignored), or an attribute of that element: "
                + "type, built-in base type, min/max occurrences, nillable, default/fixed, facets, enumeration values, "
                + "documentation, allowed child elements (choice alternatives marked) and attributes, and the file "
                + "it is declared in when that is an included or imported schema. If the path does not exist, "
                + "'found' is false and the nearest path that does is returned with its children and the declared paths "
                + "most like it (same last name, most of the other names in order). A guess whose names, the root "
                + "aside, all occur in order in the path of exactly one element (/Order/Price or /Shop/Item/Price "
                + "for /Order/Item/Price) describes that element and says so in 'requested_path'.";
    }

    @Override
    public JsonObject inputSchema() {
        return ToolSchemas.builder()
                .string("xsd_path", "Path of the XSD.", true)
                .string("instance_path", "Element path from the document root, e.g. /Order/Item/Price.", true)
                .string("attribute", "Name of an attribute of that element to describe instead.", false)
                .build();
    }

    @Override
    public ToolResult call(JsonObject arguments, ToolContext context) throws ToolException {
        ToolArgs args = new ToolArgs(arguments, ARGUMENTS);
        var file = SchemaTools.schemaFile(args, context);
        String instancePath = args.requiredString("instance_path");
        String attribute = args.optionalString("attribute").map(a -> a.startsWith("@") ? a.substring(1) : a)
                .orElse(null);
        List<String> path = XsdInstanceLocator.instancePath(instancePath);
        if (path.isEmpty()) {
            throw new ToolException("'instance_path' must name at least the root element, e.g. /Order");
        }
        SchemaCache.Loaded loaded = SchemaCache.SHARED.load(file);
        if (!loaded.ok()) {
            return SchemaTools.notParsed(loaded);
        }
        Optional<SchemaSlice> slice = SchemaSlice.describe(loaded.schema(), path, attribute);
        if (slice.isPresent()) {
            return ToolResult.ok(context.limits().truncate(slice.get().toText()), slice.get().toJson());
        }
        boolean elementMissing = XsdInstanceLocator.locateElement(loaded.schema(), path).isEmpty();
        SchemaSlice.Similar similar = elementMissing ? SchemaSlice.similarPaths(loaded.schema(), path)
                : new SchemaSlice.Similar(false, List.of());
        List<List<String>> distinct = oneForEachDeclaration(loaded.schema(), similar.paths());
        if (similar.close() && distinct.size() == 1) {
            // a guess near one element: describe that one
            Optional<SchemaSlice> near = SchemaSlice.describe(loaded.schema(), distinct.get(0), attribute);
            if (near.isPresent()) {
                String nearPath = "/" + String.join("/", distinct.get(0));
                JsonObject json = near.get().toJson();
                json.addProperty("requested_path", instancePath);
                json.addProperty("resolved", "nothing is declared at the requested path; this is the element whose "
                        + "path is most like it");
                return ToolResult.ok(context.limits().truncate("Nothing is declared at " + instancePath
                        + "; this is " + nearPath + ", the declared path most like it.\n" + near.get().toText()), json);
            }
        }
        List<String> known = attribute != null && SchemaSlice.nearestKnownPath(loaded.schema(), path).size() == path.size()
                ? path : SchemaSlice.nearestKnownPath(loaded.schema(), path);
        JsonObject result = new JsonObject();
        result.addProperty("found", false);
        StringBuilder text = new StringBuilder("Nothing is declared at ").append(instancePath)
                .append(attribute != null ? " @" + attribute : "").append('.');
        if (known.isEmpty()) {
            result.add("nearest_known_path", com.google.gson.JsonNull.INSTANCE);
            text.append(" Global elements: ").append(String.join(", ", SchemaSlice.globalElementNames(loaded.schema())));
        } else {
            String knownPath = "/" + String.join("/", known);
            result.addProperty("nearest_known_path", knownPath);
            List<String> children = SchemaSlice.childNames(loaded.schema(), known);
            com.google.gson.JsonArray array = new com.google.gson.JsonArray();
            children.forEach(array::add);
            result.add("children_of_nearest", array);
            text.append(" The nearest declared path is ").append(knownPath).append(", whose children are: ")
                    .append(children.isEmpty() ? "none" : String.join(", ", children)).append('.');
        }
        if (!distinct.isEmpty()) {
            List<String> shown = distinct.stream().limit(MAX_SIMILAR).map(p -> "/" + String.join("/", p)).toList();
            com.google.gson.JsonArray array = new com.google.gson.JsonArray();
            shown.forEach(array::add);
            result.add("similar_paths", array);
            text.append(" Declared paths most like it (describe one of them): ").append(String.join(", ", shown));
        }
        return ToolResult.ok(text.toString(), result);
    }

    /** The first of {@code paths} for each element declaration they reach, in their order. */
    private static List<List<String>> oneForEachDeclaration(org.fxt.freexmltoolkit.controls.v2.model.XsdSchema schema,
                                                            List<List<String>> paths) {
        java.util.Map<Object, List<String>> first = new java.util.IdentityHashMap<>();
        List<List<String>> out = new java.util.ArrayList<>();
        for (List<String> p : paths.subList(0, Math.min(paths.size(), MAX_LOCATED))) {
            XsdInstanceLocator.locateElement(schema, p).ifPresent(located -> {
                if (first.putIfAbsent(located.declaration(), p) == null) {
                    out.add(p);
                }
            });
        }
        return out;
    }
}
