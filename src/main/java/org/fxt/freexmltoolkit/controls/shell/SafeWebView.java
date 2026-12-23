package org.fxt.freexmltoolkit.controls.shell;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.application.Platform;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * HTML previews of documents (HTML files, XSLT output, generated documentation) show content the
 * user did not write. By default a preview therefore runs no JavaScript, loads nothing from the
 * network (a Content-Security-Policy is put into the page: images, styles and fonts only as
 * {@code data:} or local files), opens no popups and does not navigate to remote pages when a link
 * is clicked. The setting {@value #ALLOW_ACTIVE_CONTENT} switches this off (also lockable by the
 * administrator policy). See docs/administer/threat-model.md.
 */
public final class SafeWebView {

    private static final Logger logger = LogManager.getLogger(SafeWebView.class);

    /** Settings key: {@code true} allows JavaScript and remote content in HTML previews. */
    public static final String ALLOW_ACTIVE_CONTENT = "security.htmlPreview.allowActiveContent";

    /** The policy put into a page when active content is not allowed. */
    static final String POLICY = "default-src 'none'; img-src data: file:; style-src 'unsafe-inline' data: file:; "
            + "font-src data: file:; media-src data: file:";

    /** The policy of a report the application itself made: its own inline script runs, nothing loads from the network. */
    static final String REPORT_POLICY = POLICY + "; script-src 'unsafe-inline'";

    /** Everything up to a leading doctype: white space, an XML declaration, the doctype itself. */
    private static final Pattern PROLOG =
            Pattern.compile("\\A\\uFEFF?\\s*(?:<\\?[^>]*>\\s*)?<!doctype[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern META_REFRESH_HINT = Pattern.compile("http-equiv", Pattern.CASE_INSENSITIVE);

    private SafeWebView() {
    }

    /** @return whether the user (or the administrator) allowed JavaScript and remote content */
    public static boolean activeContentAllowed() {
        try {
            return Boolean.parseBoolean(ServiceRegistry.get(PropertiesService.class).get(ALLOW_ACTIVE_CONTENT));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * A WebView for previews, configured as the setting says.
     *
     * @return the view; load content with {@link #load(WebView, String)}
     */
    public static WebView create() {
        WebView view = new WebView();
        configure(view.getEngine(), activeContentAllowed());
        return view;
    }

    /** Applies the restrictions to an engine (no-op except popups when {@code allowActive}). */
    static void configure(WebEngine engine, boolean allowActive) {
        engine.setJavaScriptEnabled(allowActive);
        engine.setCreatePopupHandler(features -> null);    // no new windows
        if (allowActive) {
            return;
        }
        engine.locationProperty().addListener((obs, old, location) -> {
            if (isRemote(location)) {
                // a clicked link: stay on the preview instead of loading a remote page
                logger.info("HTML preview: navigation to {} blocked", location);
                Platform.runLater(() -> engine.getLoadWorker().cancel());
            }
        });
    }

    /** Loads {@code html} into a preview created by {@link #create()}. */
    public static void load(WebView view, String html) {
        load(view, html, false);
    }

    /**
     * Loads {@code html} into a preview created by {@link #create()}.
     *
     * @param appReport a report the application itself made: its inline script runs even when active content is not
     *                  allowed, under a policy that still loads nothing from the network
     */
    public static void load(WebView view, String html, boolean appReport) {
        boolean allowActive = activeContentAllowed();
        view.getEngine().setJavaScriptEnabled(allowActive || appReport);
        view.getEngine().loadContent(allowActive ? nullToEmpty(html)
                : withPolicy(html, appReport ? REPORT_POLICY : POLICY));
    }

    /** @return the page with a Content-Security-Policy that blocks scripts and remote resources */
    public static String withPolicy(String html) {
        return withPolicy(html, POLICY);
    }

    private static String withPolicy(String html, String policy) {
        String page = nullToEmpty(html);
        String meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"" + policy + "\">";
        if (META_REFRESH_HINT.matcher(page).find()) {
            page = withoutRefresh(page);
        }
        // In front of everything the page brings: a policy further down does not apply to what the parser met before
        // it, and a "<head>" found by searching may sit in a comment. The parser makes <html><head> around it, a later
        // <html> or <head> tag of the page only adds its attributes.
        Matcher prolog = PROLOG.matcher(page);
        int at = prolog.lookingAt() ? prolog.end() : 0;
        String doctype = at == 0 && page.toLowerCase(Locale.ROOT).contains("<!doctype") ? "<!DOCTYPE html>" : "";
        return page.substring(0, at) + doctype + meta + page.substring(at);
    }

    /** A page that sends itself elsewhere ({@code <meta http-equiv="refresh">}) stays: the policy does not cover it. */
    private static String withoutRefresh(String page) {
        org.jsoup.nodes.Document document = org.jsoup.Jsoup.parse(page);
        document.outputSettings().prettyPrint(false);
        var refresh = document.select("meta[http-equiv]");
        refresh.removeIf(meta -> !meta.attr("http-equiv").strip().equalsIgnoreCase("refresh"));
        if (refresh.isEmpty()) {
            return page;
        }
        refresh.remove();
        return document.outerHtml();
    }

    static boolean isRemote(String location) {
        if (location == null) {
            return false;
        }
        String lower = location.toLowerCase(Locale.ROOT);
        return lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("ftp:");
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
