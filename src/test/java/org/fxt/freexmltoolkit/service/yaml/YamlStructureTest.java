package org.fxt.freexmltoolkit.service.yaml;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** {@link YamlStructure} and {@link YamlLint}: anchors, aliases, merges, styles, tags, comments, typing hints. */
public class YamlStructureTest {

    public static final String YAML = """
            # yaml-language-server: $schema=./app.schema.json
            name: shop
            # the port it listens on
            port: 8080 # http
            mode: on
            version: 1.10
            defaults: &defaults
              host: localhost
              pool: 5
            db:
              <<: *defaults
              pool: 10
            backup: *defaults
            note: |-
              multi
              line
            quoted: "x"
            ref: !Ref Other
            """;

    @Test
    void anchorsAliasesAndMerges() {
        YamlStructure s = YamlStructure.of(YAML);
        assertEquals("defaults", s.info(List.of("defaults")).anchor());
        assertEquals("defaults", s.info(List.of("backup")).aliasOf());
        assertEquals(List.of(List.of("db"), List.of("backup")),
                s.aliasesOf("defaults").stream().map(YamlStructure.Alias::path).toList());
        YamlStructure.Info db = s.info(List.of("db"));
        assertEquals(List.of("defaults"), db.merges());
        assertEquals(Map.of("host", "defaults"), db.inherited());
        assertEquals(Map.of("pool", "defaults"), db.overridden());
    }

    @Test
    void stylesTagsCommentsAndTypes() {
        YamlStructure s = YamlStructure.of(YAML);
        YamlStructure.Info note = s.info(List.of("note"));
        assertEquals("literal", note.style());
        assertEquals("strip", note.chomping());
        assertEquals("double", s.info(List.of("quoted")).style());
        assertEquals("!Ref", s.info(List.of("ref")).tag());
        assertEquals("integer", s.info(List.of("port")).readAs());
        assertEquals("the port it listens on\nhttp", s.info(List.of("port")).comment());
        assertEquals(4, s.info(List.of("port")).line());
        assertEquals(".db.pool", YamlStructure.yqPath(List.of("db", "pool"), false));
        assertEquals(".tags[0]", YamlStructure.yqPath(List.of(1, "tags", 0), true));
    }

    @Test
    void lintFindsImplicitTypes() {
        var findings = YamlLint.check(YamlStructure.of(YAML));
        List<String> codes = findings.stream().map(f -> f.code() + "@" + f.path()).toList();
        assertTrue(codes.contains("implicit-type@[mode]"), codes.toString());
        assertTrue(codes.contains("implicit-type@[version]"), codes.toString());
        assertFalse(codes.contains("unused-anchor@[defaults]"), codes.toString());
        assertEquals(2, YamlStructure.of("a: 1\n---\nb: 2\n").documents());
    }
}
