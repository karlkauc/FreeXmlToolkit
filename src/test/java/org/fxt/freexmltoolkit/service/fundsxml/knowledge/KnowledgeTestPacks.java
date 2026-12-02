package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

/** A tiny knowledge pack (three elements, one TPT datapoint, one rule) for tests that need no real one. */
final class KnowledgeTestPacks {

    private KnowledgeTestPacks() {
    }

    static String json(String version) {
        return """
                {"format_version": 1, "schema_version": "%s", "source": {"commit": "test"}, "counts": {},
                 "templates": [{"template": "TPT", "version": "8.0", "container": "/FundsXML4/ControlData"}],
                 "types": {
                   "{FundsXML4}": {"kind": "complex", "anonymous": true, "children": ["{FundsXML4}/ControlData"]},
                   "ControlDataType": {"kind": "complex", "children": ["ControlDataType/ContentDate"]}},
                 "elements": {
                   "FundsXML4": {"name": "FundsXML4", "type": "{FundsXML4}", "min": 1, "max": 1, "required": true},
                   "{FundsXML4}/ControlData": {"name": "ControlData", "type": "ControlDataType", "min": 1, "max": 1,
                     "required": true, "doc": {"en": "Control data of the document", "de": "Steuerdaten"}},
                   "ControlDataType/ContentDate": {"name": "ContentDate", "type": "xs:date", "min": 1, "max": 1,
                     "required": true, "doc": {"en": "Date the content refers to"}, "since": "4.2.12"}},
                 "paths": [["/FundsXML4", "FundsXML4"], ["/FundsXML4/ControlData", "{FundsXML4}/ControlData"],
                           ["/FundsXML4/ControlData/ContentDate", "ControlDataType/ContentDate"]],
                 "recursive_paths": [],
                 "fields": [{"template": "TPT", "version": "8.0", "kind": "field", "code": "1", "label": "Content date",
                             "path": "/FundsXML4/ControlData/ContentDate"}],
                 "changes": {"since": {"4.2.12": {"elements": ["ControlDataType/ContentDate"], "types": []}},
                             "deprecated": {"elements": [], "types": []},
                             "changelog": [{"version": "4.2.12", "status": "unreleased",
                                            "sections": {"Added": ["ContentDate"]}}]},
                 "rules": [{"id": "document-structure", "title": "Document structure", "keywords": ["root"],
                            "text": "Every document starts with `/FundsXML4/ControlData`.\n",
                            "paths": ["/FundsXML4/ControlData"]}]}
                """.formatted(version);
    }

    /** Writes {@code fundsxml-knowledge-<version>.json.gz} into a folder. */
    static Path write(Path dir, String version) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("fundsxml-knowledge-" + version + ".json.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
            out.write(json(version).getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }
}
