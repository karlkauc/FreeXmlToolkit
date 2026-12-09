package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.web.WebView;
import javafx.stage.Stage;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Every in-page link of the rule report (sidebar, heatmap, rule codes) lands on its target below the sticky header
 * bar and below a sticky table head (the rule catalogue's rows were hidden behind it) - with the report's script, as in a browser, and without
 * it, as in the application's preview, which runs no scripts by default.
 */
@ExtendWith(ApplicationExtension.class)
class PkReportAnchorsTest {

    /** Jumps to every {@code href="#…"} target as the report does (open the details, scroll) and checks it shows. */
    private static final String CHECK = """
            (function () {
              var ids = [];
              document.querySelectorAll('a[href^="#"]').forEach(function (a) {
                var id = a.getAttribute('href').substring(1);
                if (id && ids.indexOf(id) < 0) { ids.push(id); }
              });
              var bad = [];
              var bar = document.querySelector('header.top');
              ids.forEach(function (id) {
                var el = document.getElementById(id);
                if (!el) { bad.push('missing ' + id); return; }
                if (el === bar) { return; } // "Nach oben": the header bar itself
                for (var p = el; p; p = p.parentElement) { if (p.tagName === 'DETAILS') { p.open = true; } }
                window.dispatchEvent(new Event('resize'));
                window.scrollTo(0, 0);
                el.scrollIntoView();
                var top = el.getBoundingClientRect().top;
                var cover = getComputedStyle(bar).position === 'sticky' ? bar.getBoundingClientRect().bottom : 0;
                var table = el.tagName === 'TR' ? el.closest('table') : null;
                var th = table ? table.querySelector('thead th') : null;
                if (th && getComputedStyle(th).position === 'sticky') { cover = Math.max(cover, th.getBoundingClientRect().bottom); }
                var atEnd = Math.abs(window.scrollY - (document.documentElement.scrollHeight - window.innerHeight)) < 2;
                if (top < cover - 1 && !atEnd) { bad.push(id + ' at ' + Math.round(top) + ' under ' + Math.round(cover)); }
              });
              var toc = document.querySelectorAll('aside.toc a[href^="#"]').length;
              return ids.length + '|' + bad.join(', ') + '|' + toc;
            })()""";

    private static String report;
    private WebView view;

    @BeforeAll
    static void render() throws Exception {
        String xml;
        try (InputStream in = PkReportAnchorsTest.class
                .getResourceAsStream("/plugins/pkmeldewesen/examples/01.pfq.20260331.00001.test.xml")) {
            xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        // a finding in the look-through too, so that every kind of target is in the report
        xml = xml.replace("<Wert_C1010PK>AT000FXT1015</Wert_C1010PK>", "<Wert_C1010PK>AT000FXT1016</Wert_C1010PK>");
        report = PkRuleCheck.htmlReport(xml, "report.xml", PkRuleCheck.Options.defaults());
    }

    @Start
    void start(Stage stage) {
        view = new WebView();
        stage.setScene(new Scene(view, 900, 700));
        stage.show();
    }

    private String check(String html) throws Exception {
        AtomicBoolean loaded = new AtomicBoolean();
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            view.getEngine().getLoadWorker().stateProperty().addListener((obs, o, n) -> {
                if (n == Worker.State.SUCCEEDED) {
                    loaded.set(true);
                }
            });
            view.getEngine().loadContent(html);
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, loaded::get);
        return WaitForAsyncUtils.waitForAsyncFx(10_000, () -> String.valueOf(view.getEngine().executeScript(CHECK)));
    }

    @Test
    void everyLinkLandsInViewWithTheScript() throws Exception {
        String[] result = check(report).split("\\|", -1);
        assertTrue(Integer.parseInt(result[0]) > 100, "headings, findings and the rule catalogue: " + result[0]);
        assertEquals("", result[1]);
        assertTrue(Integer.parseInt(result[2]) >= 10, "the sidebar: sections, VRG and their groups: " + result[2]);
    }

    @Test
    void everyLinkLandsInViewWithoutTheScript() throws Exception {
        int script = report.lastIndexOf("<script>");
        String noScript = report.substring(0, script) + report.substring(report.indexOf("</script>", script) + 9);
        assertTrue(noScript.contains("class=\"no-js\""));
        assertEquals(List.of(""), List.of(check(noScript).split("\\|", -1)[1]));
    }
}
