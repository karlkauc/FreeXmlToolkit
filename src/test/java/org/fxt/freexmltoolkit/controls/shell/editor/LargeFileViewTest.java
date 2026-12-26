package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.largefile.LargeFileIndex;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The Large File Viewer: indexing, go to line, selection and copy, find, opening a large file. */
@ExtendWith(ApplicationExtension.class)
class LargeFileViewTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void reset() {
        EditorFileSync.largeFileAnswer = null;
        LargeFileView.maxHits = 10_000;
    }

    private static Path orders(Path dir, int count) throws Exception {
        Path file = dir.resolve("orders.xml");
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<orders>\n");
            for (int i = 1; i <= count; i++) {
                out.write("  <order id=\"" + i + "\"><amount>" + (i * 3) + "</amount></order>\n");
            }
            out.write("</orders>\n");
        }
        return file;
    }

    private LargeFileView open(Path file) throws Exception {
        LargeFileView view = WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openLargeFileViewer(file));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.indexForTesting() != null));
        return view;
    }

    @Test
    void goToLineSelectCopyAndFind(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 20_000);
        LargeFileView view = open(file);
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::infoForTesting).contains("20,002 lines"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setLineForTesting("15000");
            view.onGoToLine();
            return null;
        });
        assertEquals(14_999, WaitForAsyncUtils.waitForAsyncFx(2000, view::selectionForTesting)[0]);
        WaitForAsyncUtils.waitForFxEvents();
        int first = WaitForAsyncUtils.waitForAsyncFx(2000, view::firstVisibleRowForTesting);
        assertTrue(first > 14_900 && first <= 14_999, "scrolled to the line: " + first + " "
                + WaitForAsyncUtils.waitForAsyncFx(2000, view::flowStateForTesting));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting).startsWith("Line 15,000"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.showRow(1);
            view.copySelectionForTesting();
            return null;
        });
        assertEquals("  <order id=\"1\"><amount>3</amount></order>",
                WaitForAsyncUtils.waitForAsyncFx(2000, () -> Clipboard.getSystemClipboard().getString()));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFindForTesting("id=\"1999\\d\"", true);
            view.onFind();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.hitsForTesting().size() == 10));
        assertEquals(19_991, WaitForAsyncUtils.waitForAsyncFx(2000, view::hitsForTesting).get(0).line());
        assertEquals(19_990, WaitForAsyncUtils.waitForAsyncFx(2000, view::selectionForTesting)[0],
                "the first hit is shown");
    }

    @Test
    void searchOnlyInAttributeValues(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 30);
        LargeFileView view = open(file);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFindForTesting("1", false);
            view.setWhereForTesting(org.fxt.freexmltoolkit.service.largefile.LargeSearchScope.ATTRIBUTE_VALUES);
            view.onFind();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.isBusyForTesting() && !view.hitsForTesting().isEmpty()));
        List<LargeFileIndex.Hit> hits = WaitForAsyncUtils.waitForAsyncFx(2000, view::hitsForTesting);
        // ids 1, 10-19 (11 twice), 21: 13 matches; the "1"s in amounts (12, 15, 18, 21 ...) do not count
        assertEquals(13, hits.size());
        for (LargeFileIndex.Hit hit : hits) {
            int open = hit.text().indexOf("id=\"") + 4;
            assertTrue(hit.start() >= open && hit.end() <= hit.text().indexOf('"', open), hit.text());
        }
    }

    @Test
    void f3SearchesOnPastTheListCountAllAndFindInAnElement(@TempDir Path dir) throws Exception {
        LargeFileView.maxHits = 3;
        Path file = orders(dir, 20_000);
        LargeFileView view = open(file);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFindForTesting("<amount>\\d*00</amount>", true);
            view.onFind();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.isBusyForTesting() && view.hitsForTesting().size() == 3));
        // amounts i*3 ending in 00: i = 100, 200, 300 ... lines 101, 201, 301
        assertEquals(List.of(101L, 201L, 301L),
                WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.hitsForTesting().stream().map(h -> h.line()).toList()));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting).contains("F3"),
                WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting));
        // F3 F3 F3 from the first hit: the third press goes past the list
        for (int i = 0; i < 3; i++) {
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.nextHitForTesting(1);
                return null;
            });
            WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS,
                    () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> !view.isBusyForTesting()));
        }
        assertEquals(4, WaitForAsyncUtils.waitForAsyncFx(2000, view::hitsForTesting).size());
        assertEquals(400, WaitForAsyncUtils.waitForAsyncFx(2000, view::selectionForTesting)[0], "line 401 shown");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.countAllMatches();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> !view.isBusyForTesting()));
        assertEquals("200 matches in total.", WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting));

        // limited to one order element: only its line
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.selectStructureForTesting();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.recordsForTesting().size() > 600));
        LargeXmlStructure.Node order600 = WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.recordsForTesting().get(599));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.findInElement(order600);
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.isBusyForTesting() && view.hitsForTesting().size() == 1));
        assertEquals(601, WaitForAsyncUtils.waitForAsyncFx(2000, view::hitsForTesting).get(0).line());
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting).startsWith("In /orders[1]/order[600]: "),
                WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.onClearScope();
            view.onFind();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.isBusyForTesting() && view.hitsForTesting().size() == 3));
    }

    @Test
    void bookmarksByOffsetNextOnTheRailBackAndOpenedFromTheList(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 20_000);
        org.fxt.freexmltoolkit.service.bookmarks.BookmarkService bookmarks =
                org.fxt.freexmltoolkit.service.bookmarks.BookmarkService.getInstance();
        String key = org.fxt.freexmltoolkit.service.bookmarks.BookmarkService.keyOf(file);
        bookmarks.clear(key);
        try {
            LargeFileView view = open(file);
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.showRow(100);
                view.toggleBookmark();
                view.showRow(15_000);
                view.toggleBookmark();
                return null;
            });
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(2, bookmarks.forKey(key).size());
            assertEquals(15_001, bookmarks.forKey(key).getLast().line());
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting).startsWith("Bookmark set on line 15,001"));
            assertEquals(2, WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.railForTesting().marks(LargeFileScrollRail.Mark.BOOKMARK).length));

            // F2 goes round: from 15,000 to the first, then to the second
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.nextBookmark(true);
                return null;
            });
            assertEquals(100, WaitForAsyncUtils.waitForAsyncFx(2000, view::currentRowForTesting));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.nextBookmark(true);
                return null;
            });
            assertEquals(15_000, WaitForAsyncUtils.waitForAsyncFx(2000, view::currentRowForTesting));

            // Alt+← walks the jumps back, Alt+→ forward again
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.goBack(true);
                return null;
            });
            assertEquals(100, WaitForAsyncUtils.waitForAsyncFx(2000, view::currentRowForTesting));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.goBack(false);
                return null;
            });
            assertEquals(15_000, WaitForAsyncUtils.waitForAsyncFx(2000, view::currentRowForTesting));

            // opened from the Bookmarks panel / Ctrl+1…9: the viewer shows the line
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.showRow(5);
                host.openBookmark(key, 101);
                return null;
            });
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(100, WaitForAsyncUtils.waitForAsyncFx(2000, view::currentRowForTesting));
        } finally {
            bookmarks.clear(key);
        }
    }

    @Test
    void theStartOfTheFileCanBeReadWhileTheRestIsIndexed(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 400_000);
        java.util.List<Long> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        LargeFileView[] opened = new LargeFileView[1];
        String[] texts = new String[2];
        org.fxt.freexmltoolkit.service.largefile.LargeFileIndex.setPartialFirstMs(0);
        LargeFileView.partialObserver = part -> {
            LargeFileView view = opened[0];
            seen.add(part.rowCount());
            if (seen.size() == 1 && view != null) {
                texts[0] = view.statusForTesting();
                texts[1] = view.infoForTesting();
                view.showRow(500);   // the user reads and selects while indexing
            }
        };
        try {
            LargeFileView view = WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
                LargeFileView v = host.openLargeFileViewer(file);
                opened[0] = v;
                return v;
            });
            WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.indexForTesting() != null && !view.isBusyForTesting()));
            assertFalse(seen.isEmpty(), "partial indexes were shown");
            assertTrue(seen.getFirst() < 400_002);
            assertTrue(texts[0].startsWith("You can read the start"), texts[0]);
            assertTrue(texts[1].contains("lines so far · indexing"), texts[1]);
            assertEquals(500, WaitForAsyncUtils.waitForAsyncFx(2000, view::currentRowForTesting),
                    "the place chosen while indexing stays");
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::infoForTesting).contains("400,002 lines"));
            assertEquals(null, WaitForAsyncUtils.waitForAsyncFx(2000, view::partialIndexForTesting));
        } finally {
            LargeFileView.partialObserver = null;
            org.fxt.freexmltoolkit.service.largefile.LargeFileIndex.setPartialFirstMs(400);
        }
    }

    @Test
    void structureTreeRecordsShowInTextAndExtract(@TempDir Path dir) throws Exception {
        Path file = orders(dir, 2_500);
        LargeFileView view = open(file);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.selectStructureForTesting();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.recordsForTesting().size() == LargeFileView.PAGE));
        assertEquals(List.of("#", "Element", "@id", "amount"),
                WaitForAsyncUtils.waitForAsyncFx(2000, view::recordColumnsForTesting));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::recordsLabelForTesting)
                .startsWith("Children of /orders[1]: 1–1,000 loaded, more available"));
        var root = WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.treeForTesting().getRoot());
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.getChildren().size() == LargeFileView.PAGE + 1);
        assertEquals("order id=\"1\"", LargeFileStructurePane.label(
                (org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node) root.getChildren().get(0).getValue()));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.structurePaneForTesting().onLoadMore();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.recordsForTesting().size() == 2 * LargeFileView.PAGE));
        assertEquals(2_001, root.getChildren().size(), "the tree got the page too, and a new Load more entry");

        var tenth = WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.recordsForTesting().get(9));
        assertEquals("/orders[1]/order[10]", tenth.xpath());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.showInText(tenth);
            return null;
        });
        assertEquals(10, WaitForAsyncUtils.waitForAsyncFx(2000, view::selectionForTesting)[0], "line 11, row 10");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.structurePaneForTesting().extract(tenth);
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveText().map(t -> t.startsWith("<order id=\"10\">")).orElse(false)));
        assertEquals("<order id=\"10\"><amount>30</amount></order>",
                WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveText().orElse("")));
    }

    @Test
    void structureIndexFindsChildrenFarIntoTheFileWithoutCounting(@TempDir Path dir) throws Exception {
        long minSize = LargeFileView.structureIndexMinSize;
        long interval = LargeFileView.structureIndexInterval;
        LargeFileView.structureIndexMinSize = 0;
        LargeFileView.structureIndexInterval = 16 * 1024;
        try {
            Path file = orders(dir, 20_000);
            LargeFileView view = open(file);
            WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.structureForTesting() != null && view.structureForTesting().checkpoints() != null));
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::infoForTesting).contains("structure index ready"));
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.structureForTesting().checkpoints().size()) > 10);

            WaitForAsyncUtils.waitForAsyncFx(2000, view::selectStructureForTesting);
            WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.recordsForTesting().size() == LargeFileView.PAGE));
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::recordsLabelForTesting).contains("20,000"),
                    "the total is known from the index: " + WaitForAsyncUtils.waitForAsyncFx(2000, view::recordsLabelForTesting));

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.structurePaneForTesting().setChildForTesting("19500");
                view.structurePaneForTesting().onGoToChild();
            });
            WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                var selected = view.structurePaneForTesting().recordsTable().getSelectionModel().getSelectedItem();
                return selected != null && selected.index() == 19_499;
            }));
            var selected = WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.structurePaneForTesting().recordsTable().getSelectionModel().getSelectedItem());
            assertEquals("/orders[1]/order[19500]", selected.xpath());
            assertEquals("19500", selected.fields().get("@id"));
        } finally {
            LargeFileView.structureIndexMinSize = minSize;
            LargeFileView.structureIndexInterval = interval;
        }
    }

    @Test
    void aWindowOfRowsReachesEveryRowOfAFileLargerThanTheWindow(@TempDir Path dir) throws Exception {
        int window = LargeFileView.rowWindow;
        int margin = LargeFileView.rebaseMargin;
        LargeFileView.rowWindow = 5_000;
        LargeFileView.rebaseMargin = 200;
        try {
            LargeFileView view = open(orders(dir, 20_000));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.showRow(19_000));
            WaitForAsyncUtils.waitForFxEvents();
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::windowBaseForTesting) > 0, "the window moved");
            assertEquals(19_000, WaitForAsyncUtils.waitForAsyncFx(2000, view::selectionForTesting)[0]);
            assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting).startsWith("Line 19,001"));

            // End / Home go to the file's last / first row, not the window's
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.showRow(0));
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(0, WaitForAsyncUtils.waitForAsyncFx(2000, view::windowBaseForTesting));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.showRow(Long.MAX_VALUE));
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(20_001, WaitForAsyncUtils.waitForAsyncFx(2000, view::selectionForTesting)[0], "the last row");

            // the rail moves anywhere; the thumb follows
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.scrollToRow(10_000));
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> Math.abs(view.firstVisibleFileRowForTesting() - 10_000) <= 5));
            double thumb = WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.railForTesting().thumbFraction());
            assertEquals(0.5, thumb, 0.01);

            // scrolling to the window's edge moves the window on
            long base = WaitForAsyncUtils.waitForAsyncFx(2000, view::windowBaseForTesting);
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.scrollToRow(base + 4_950));
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.windowBaseForTesting() != base));
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(base + 4_950, WaitForAsyncUtils.waitForAsyncFx(2000, view::firstVisibleFileRowForTesting), 5);

            // search hits are marked on the rail
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                view.setFindForTesting("id=\"1999\\d\"", true);
                view.onFind();
            });
            WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.railForTesting().marks(LargeFileScrollRail.Mark.HIT).length == 10));
            assertEquals(0.9995, WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> view.railForTesting().marks(LargeFileScrollRail.Mark.HIT))[0], 0.001);
        } finally {
            LargeFileView.rowWindow = window;
            LargeFileView.rebaseMargin = margin;
        }
    }

    @Test
    void validatesAgainstASchemaAndListsProblems(@TempDir Path dir) throws Exception {
        Path xsd = Files.writeString(dir.resolve("orders.xsd"), """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                  <xs:element name="orders"><xs:complexType><xs:sequence>
                    <xs:element name="order" maxOccurs="unbounded"><xs:complexType><xs:sequence>
                      <xs:element name="amount" type="xs:short"/>
                    </xs:sequence><xs:attribute name="id" type="xs:int"/></xs:complexType></xs:element>
                  </xs:sequence></xs:complexType></xs:element>
                </xs:schema>
                """);
        Path file = orders(dir, 20_000);   // amount = 3 * id: above 32767 from order 10,923 on
        LargeFileView view = open(file);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.validate(xsd.toFile(), true);
            return null;
        });
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.problemsForTesting().isEmpty()));
        var problems = WaitForAsyncUtils.waitForAsyncFx(2000, view::problemsForTesting);
        assertEquals(10_924, problems.get(0).line(), "order 10,923 is on line 10,924");
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, view::problemsLabelForTesting)
                .startsWith("orders.xsd: 1,000+ problems (stopped after 1000)"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.validate(null, false);
            return null;
        });
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.problemsLabelForTesting().startsWith("The document is well-formed.")));
    }

    /** Telemetry: the menu downloaded the declared schema on the FX thread and froze the window. */
    @Test
    void looksForTheDeclaredSchemaOffTheFxThread(@TempDir Path dir) throws Exception {
        Path xsd = Files.writeString(dir.resolve("orders.xsd"), """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema"><xs:element name="orders"/></xs:schema>
                """);
        LargeFileView view = open(orders(dir, 30));
        List<Boolean> onFxThread = new java.util.concurrent.CopyOnWriteArrayList<>();
        view.declaredSchemaFinder = file -> {
            onFxThread.add(javafx.application.Platform.isFxApplicationThread());
            return onFxThread.size() == 1 ? null : xsd.toFile(); // the first look fails, as without a network
        };
        var menu = (javafx.scene.control.MenuButton) view.lookup("#large-file-validate");
        var item = menu.getItems().stream().filter(i -> "large-file-validate-declared".equals(i.getId()))
                .findFirst().orElseThrow();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> menu.getOnShowing().handle(null));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> item.isDisable() && item.getText().endsWith("(none)")));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> menu.getOnShowing().handle(null));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !item.isDisable() && item.getText().equals("Against orders.xsd")));

        WaitForAsyncUtils.waitForAsyncFx(2000, view::onValidateDeclared);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.problemsLabelForTesting().contains("orders.xsd")));
        assertEquals(List.of(false, false, false), onFxThread);
    }

    @Test
    void highlightsXml() {
        List<Text> parts = LargeFileView.highlight("<a id=\"1\">x<!-- c --></a>");
        assertEquals("<a", parts.get(0).getText());
        assertTrue(parts.get(0).getStyleClass().contains("fxt-lf-tag"));
        assertTrue(parts.stream().anyMatch(t -> t.getText().equals("id") && t.getStyleClass().contains("fxt-lf-attr")));
        assertTrue(parts.stream().anyMatch(t -> t.getText().equals("\"1\"") && t.getStyleClass().contains("fxt-lf-value")));
        assertTrue(parts.stream().anyMatch(t -> t.getText().equals("<!-- c -->") && t.getStyleClass().contains("fxt-lf-comment")));
        assertEquals("<a id=\"1\">x<!-- c --></a>", parts.stream().map(Text::getText).reduce("", String::concat));
    }

    @Test
    void highlightingALongRowWithoutAttributesIsLinear() {
        // telemetry 3.9.2: rows of Base64 data (4 KB of name characters, no "=") froze the viewer for 22 s - the
        // attribute-name token tried every position of the run to its end (9 s for one screen of such rows)
        String base64Row = "<data>" + "QUJDRA".repeat(680) + "</data>";
        String plainRow = "A".repeat(LargeFileIndex.MAX_ROW_BYTES);
        long started = System.nanoTime();
        for (int i = 0; i < 40; i++) {
            LargeFileView.highlight(base64Row);
            LargeFileView.highlight(plainRow);
        }
        long millis = (System.nanoTime() - started) / 1_000_000;
        assertTrue(millis < 2000, "one screen of 4 KB rows took " + millis + " ms");
        assertEquals(base64Row, LargeFileView.highlight(base64Row).stream().map(Text::getText).reduce("", String::concat));
        // an attribute name still needs its "=": a name at the end of a long run is found, a run inside one is not split
        List<Text> parts = LargeFileView.highlight("<a " + "x".repeat(3000) + "=\"1\" b-c:d = '2'>");
        assertTrue(parts.stream().anyMatch(t -> t.getText().equals("x".repeat(3000)) && t.getStyleClass().contains("fxt-lf-attr")));
        assertTrue(parts.stream().anyMatch(t -> t.getText().equals("b-c:d") && t.getStyleClass().contains("fxt-lf-attr")));
    }

    @Test
    void aLargeFileCanOpenInTheViewer(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("big.xml");
        byte[] line = "<r>0123456789012345678901234567890123456789012345678901234567890123456789</r>\n"
                .getBytes(StandardCharsets.UTF_8);
        long target = LargeFileGuard.WARN_BYTES + 1024;
        try (var out = new java.io.BufferedOutputStream(Files.newOutputStream(file), 1 << 20)) {
            for (long written = 0; written < target; written += line.length) {
                out.write(line);
            }
        }
        boolean[] asked = {false};
        Object[] statusWhileAsked = {null};
        EditorFileSync.largeFileAnswer = (path, tooLarge) -> {
            asked[0] = true;
            statusWhileAsked[0] = host.activeSchemaStatusProperty().get();
            return EditorFileSync.LargeFileChoice.VIEWER;
        };
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.lookup("#large-file-flow") != null));
        assertTrue(asked[0]);
        assertEquals(EditorHost.SchemaStatus.NONE, statusWhileAsked[0],
                "no \"Detecting XSD…\" while the question is open: nothing is read yet");
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getOpenDocuments().stream().anyMatch(d -> file.equals(d.getPath()))),
                "no editor tab for the file");
        LargeFileView view = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openLargeFileViewer(file));
        assertEquals(1, WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.lookupAll(".fxt-large-file-view").size()), "the open viewer is reused");
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.indexForTesting() != null));
    }

    @Test
    void increaseMemoryClosesTheTabAndOpensTheSetting(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("big.xml");
        byte[] line = "<r>0123456789012345678901234567890123456789012345678901234567890123456789</r>\n"
                .getBytes(StandardCharsets.UTF_8);
        try (var out = new java.io.BufferedOutputStream(Files.newOutputStream(file), 1 << 20)) {
            for (long written = 0; written < LargeFileGuard.WARN_BYTES + 1024; written += line.length) {
                out.write(line);
            }
        }
        int[] opened = {0};
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setMemorySettingsOpener(() -> opened[0]++);
            return null;
        });
        EditorFileSync.largeFileAnswer = (path, tooLarge) -> EditorFileSync.LargeFileChoice.MEMORY;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> opened[0] == 1);
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getOpenDocuments().stream().anyMatch(d -> file.equals(d.getPath()))),
                "no editor tab for the file");
    }
}
