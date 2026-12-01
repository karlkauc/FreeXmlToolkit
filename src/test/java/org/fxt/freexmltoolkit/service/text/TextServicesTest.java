package org.fxt.freexmltoolkit.service.text;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link TextIndex}, {@link TextValues}, {@link KeyValueFile}, {@link LogFile}, {@link TextLint}, {@link TextCleanup}. */
class TextServicesTest {

    @Test
    void factsOfAText() {
        String text = "Notes\r\n\tindented\n  spaced \nnb sp​";
        TextIndex index = TextIndex.of(text);
        assertEquals(4, index.lines());
        assertEquals("mixed", index.lineEndings());
        assertEquals("mixed", index.indentation());
        assertEquals(1, index.trailingSpaceLines());
        assertFalse(index.finalLineBreak());
        assertEquals(List.of(0x00A0, 0x200B), index.invisibles().stream().map(TextIndex.Invisible::codePoint).toList());
        assertEquals("NO-BREAK SPACE", TextIndex.nameOf(0x00A0));
        assertEquals("U+00A0", TextIndex.codeOf(0x00A0));
        int[] word = index.wordAt(text.indexOf("indented") + 2);
        assertEquals("indented", text.substring(word[0], word[1]));
        assertEquals(3, index.lineOf(text.indexOf("spaced")));
    }

    @Test
    void valuesAreRecognisedAndChecked() {
        String text = "ISIN AT0000A0E9W5 bad DE0005557509, LEI 5299000J2N45DDNE4Y28, see https://example.org/x and /tmp/a.txt,"
                + " mail a.b@example.org, id 123e4567-e89b-12d3-a456-426614174000 on 2024-02-30, #ff8800, VERSION12345";
        List<String> kinds = TextValues.all(text).stream().map(v -> v.kind() + ":" + v.text() + (v.problem() == null ? "" : "!")).toList();
        assertTrue(kinds.contains("isin:AT0000A0E9W5"), kinds.toString());
        assertTrue(kinds.contains("isin:DE0005557509!"), kinds.toString());
        assertTrue(kinds.contains("lei:5299000J2N45DDNE4Y28"), kinds.toString());
        assertTrue(kinds.contains("url:https://example.org/x"), kinds.toString());
        assertTrue(kinds.contains("path:/tmp/a.txt"), kinds.toString());
        assertTrue(kinds.contains("email:a.b@example.org"), kinds.toString());
        assertTrue(kinds.stream().anyMatch(k -> k.startsWith("uuid:")), kinds.toString());
        assertTrue(kinds.contains("date:2024-02-30!"), kinds.toString());
        assertTrue(kinds.contains("color:#ff8800"), kinds.toString());
        assertTrue(kinds.stream().noneMatch(k -> k.contains("VERSION12345")), "no ISIN without a country: " + kinds);
        assertEquals("url", TextValues.at(text, text.indexOf("example.org/x")).kind());
    }

    @Test
    void keyValueFilesAndLogs() {
        String props = "# c\nname=shop\nport = 8080\ngreeting=caf\\u00e9 \\\n  au lait\nname=dup\n";
        KeyValueFile file = KeyValueFile.of(props, KeyValueFile.Kind.PROPERTIES);
        assertEquals(List.of("name", "port", "greeting", "name"), file.entries().stream().map(KeyValueFile.Entry::key).toList());
        assertEquals("8080", file.entries().get(1).value());
        assertEquals("café au lait", file.entries().get(2).value());
        assertEquals(1, file.duplicates().size());
        KeyValueFile ini = KeyValueFile.of("[db]\nhost=a\n[web]\nhost=b\n", KeyValueFile.Kind.INI);
        assertEquals(List.of("db", "web"), ini.sections().stream().map(KeyValueFile.Section::name).toList());
        assertTrue(ini.duplicates().isEmpty(), "same key in two sections");
        assertEquals(KeyValueFile.Kind.ENV, KeyValueFile.kindOf(Path.of(".env")));
        assertEquals("a b", KeyValueFile.of("export A=\"a b\"\n", KeyValueFile.Kind.ENV).entries().get(0).value());

        LogFile log = LogFile.of("2026-12-01 10:00:00 INFO start\n  detail\n2026-12-01 10:00:01 ERROR boom\n2026-12-01 10:00:02 WARNING w\n");
        assertEquals(3, log.entries().size());
        assertEquals(1, log.entryAt(2).line());
        assertEquals(java.util.Map.of("ERROR", 1, "WARN", 1, "INFO", 1), log.counts());
        assertEquals(3, log.next("ERROR", 1).line());
        assertTrue(LogFile.isLog(Path.of("app.log.1")));
    }

    @Test
    void lintAndCleanups() {
        String text = "a=1\r\nb=2\na=3 \nx y\n";
        List<String> codes = TextLint.check(TextIndex.of(text), KeyValueFile.of(text, KeyValueFile.Kind.PROPERTIES)).stream()
                .map(f -> f.code() + "@" + f.line()).toList();
        assertTrue(codes.containsAll(List.of("invisible@4", "line-endings@1", "duplicate-key@3")), codes.toString());
        assertEquals("a\nb\n", TextCleanup.lineEndings("a\r\nb\r", "\n"));
        assertEquals("a\nb", TextCleanup.trimTrailing("a  \nb\t"));
        assertEquals("    x\n  y", TextCleanup.tabsToSpaces("\tx\n  y", 4));
        assertEquals("\tx\n  y", TextCleanup.spacesToTabs("    x\n  y", 4));
        assertEquals("x y", TextCleanup.invisibles("x y​"));
        assertEquals("a\n", TextCleanup.finalLineBreak("a", "\n"));
    }
}
