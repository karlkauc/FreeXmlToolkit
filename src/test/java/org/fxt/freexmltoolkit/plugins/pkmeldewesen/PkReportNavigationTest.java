package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
 * Where am I in a long rule report: while the findings scroll, the group row of the topmost finding stays in view
 * under the table head, and the sidebar marks that group and its VRG; a filter hides the groups it leaves empty.
 * On the synthetic report with planted violations ({@code pkmeldewesen/rules-pfq.xml}).
 */
@ExtendWith(ApplicationExtension.class)
class PkReportNavigationTest {

    private static String report;
    private WebView view;

    @BeforeAll
    static void render() throws Exception {
        try (InputStream in = PkReportNavigationTest.class.getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            report = PkRuleCheck.htmlReport(xml, "rules-pfq.xml", PkRuleCheck.Options.defaults());
        }
    }

    @Start
    void start(Stage stage) {
        view = new WebView();
        stage.setScene(new Scene(view, 1300, 700));
        stage.show();
    }

    private void load() throws Exception {
        AtomicBoolean loaded = new AtomicBoolean();
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            view.getEngine().getLoadWorker().stateProperty().addListener((obs, o, n) -> {
                if (n == Worker.State.SUCCEEDED) {
                    loaded.set(true);
                }
            });
            view.getEngine().loadContent(report);
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, loaded::get);
    }

    private String js(String script) throws Exception {
        return WaitForAsyncUtils.waitForAsyncFx(10_000, () -> String.valueOf(view.getEngine().executeScript(script)));
    }

    @Test
    void theGroupOfTheTopmostFindingStaysInViewAndIsMarked() throws Exception {
        load();
        // scroll to the third group's second finding
        String result = js("""
                (function () {
                  var groups = document.querySelectorAll('table.issues tr.grp-row');
                  var g = groups[Math.min(2, groups.length - 1)];
                  var row = g.nextElementSibling.nextElementSibling || g.nextElementSibling;
                  var head = document.querySelector('table.issues thead').getBoundingClientRect().height;
                  var bar = document.querySelector('header.top').getBoundingClientRect().height;
                  window.scrollTo(0, row.getBoundingClientRect().top + window.scrollY - bar - head - g.offsetHeight - 2);
                  window.dispatchEvent(new Event('scroll'));
                  return groups.length + '|' + g.id;
                })()""");
        String[] parts = result.split("\\|");
        assertTrue(Integer.parseInt(parts[0]) >= 3, "the report has several groups: " + result);
        String group = parts[1];
        WaitForAsyncUtils.sleep(300, TimeUnit.MILLISECONDS); // the sidebar follows on the next animation frame
        String seen = js("""
                (function () {
                  var bar = document.querySelector('header.top').getBoundingClientRect().bottom;
                  var head = document.querySelector('table.issues thead').getBoundingClientRect().height;
                  var table = document.querySelector('table.issues').getBoundingClientRect();
                  var el = document.elementFromPoint(table.left + 40, bar + head + 6);
                  var row = el ? el.closest('tr') : null;
                  var current = document.querySelector('aside.toc a[aria-current="location"]');
                  return (row ? row.id : 'none') + '|' + (current ? current.getAttribute('href') : 'none');
                })()""");
        assertEquals(group + "|#" + group, seen, "the group row in view and the sidebar's mark");
    }

    @Test
    void aFilterHidesTheGroupsItEmpties() throws Exception {
        load();
        String counts = js("""
                (function () {
                  var all = document.querySelectorAll('table.issues tr.grp-row').length;
                  var f = document.getElementById('f-vrg');
                  f.value = f.options[1].value;
                  f.dispatchEvent(new Event('change'));
                  var shown = Array.prototype.filter.call(document.querySelectorAll('table.issues tr.grp-row'),
                      function (g) { return !g.hidden; });
                  var other = shown.filter(function (g) { return g.getAttribute('data-vrg') !== f.value; }).length;
                  return all + '|' + shown.length + '|' + other;
                })()""");
        String[] parts = counts.split("\\|");
        assertTrue(Integer.parseInt(parts[1]) > 0 && Integer.parseInt(parts[1]) < Integer.parseInt(parts[0]), counts);
        assertEquals("0", parts[2], "no group of another VRG stays");
    }

    @Test
    void sidebarLinksWorkInAPreviewWithoutAddress() throws Exception {
        load(); // loadContent: like the application's preview, the page has no address, so "#…" alone goes nowhere
        String result = js("""
                (function () {
                  var links = Array.prototype.slice.call(document.querySelectorAll('aside.toc a[href^="#i-"]'));
                  var target = links[links.length - 1];
                  target.click();
                  var el = document.getElementById(target.getAttribute('href').substring(1));
                  var bar = document.querySelector('header.top').getBoundingClientRect().bottom;
                  var top = el.getBoundingClientRect().top;
                  var all = document.querySelector('aside.toc a[href^="#a-"]');
                  all.click();
                  var vrg = document.getElementById(all.getAttribute('href').substring(1));
                  return (top >= bar - 1 && top < window.innerHeight / 2) + '|' + (window.scrollY > 0) + '|' + vrg.open
                      + '|' + (document.querySelector('aside.toc a[aria-current="location"]') || {}).textContent;
                })()""");
        String[] parts = result.split("\\|");
        assertEquals("true", parts[0], "the group row came into view: " + result);
        assertEquals("true", parts[1], result);
        assertEquals("true", parts[2], "the collapsed VRG of All results opened: " + result);
        assertTrue(parts[3].contains("VRG"), "the clicked VRG is marked: " + result);
    }
}
