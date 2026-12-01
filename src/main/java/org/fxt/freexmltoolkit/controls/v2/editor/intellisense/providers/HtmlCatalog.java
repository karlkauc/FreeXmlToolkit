package org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The HTML vocabulary the Properties pane explains: the common elements with a title and a short
 * description, their own attributes and the global ones (with fixed values where HTML has them),
 * the attributes an element should carry, boolean attributes, and what is obsolete in HTML5.
 */
public final class HtmlCatalog {

    /** An attribute; {@code values} are the allowed keywords, empty for free text. */
    public record Attribute(String name, String description, List<String> values, boolean bool) {
    }

    /** An element: a title ("Heading 1"), a description, its own attributes and those it should have. */
    public record Element(String name, String title, String description, List<Attribute> attributes,
                          List<String> recommended) {
    }

    private static final Map<String, Element> ELEMENTS = new LinkedHashMap<>();
    private static final Map<String, Attribute> GLOBAL = new LinkedHashMap<>();

    /** Elements without content or end tag. */
    public static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link",
            "meta", "source", "track", "wbr");
    /** Elements HTML5 made obsolete. */
    public static final Set<String> OBSOLETE_ELEMENTS = Set.of("acronym", "applet", "basefont", "big", "blink", "center",
            "dir", "font", "frame", "frameset", "isindex", "marquee", "noframes", "strike", "tt");
    /** Presentational attributes HTML5 made obsolete (CSS instead). */
    public static final Set<String> OBSOLETE_ATTRIBUTES = Set.of("align", "bgcolor", "border", "cellpadding",
            "cellspacing", "valign", "background", "frameborder", "marginheight", "marginwidth", "hspace", "vspace",
            "nowrap", "clear", "link", "vlink", "alink", "text", "language", "noshade", "compact");
    /** Attributes whose value names an id (or a space-separated list of ids). */
    public static final Set<String> ID_REFERENCES = Set.of("for", "aria-labelledby", "aria-describedby",
            "aria-controls", "aria-owns", "aria-activedescendant", "aria-details", "aria-errormessage", "list", "form",
            "headers", "popovertarget", "commandfor", "anchor");
    /** Attributes whose value is a URL. */
    public static final Set<String> URL_ATTRIBUTES = Set.of("href", "src", "action", "poster", "data", "cite",
            "formaction", "manifest", "srcset");

    private static final List<String> BOOL = List.of();

    private static Attribute a(String name, String description, String... values) {
        return new Attribute(name, description, List.of(values), false);
    }

    private static Attribute b(String name, String description) {
        return new Attribute(name, description, BOOL, true);
    }

    private static void e(String name, String title, String description, List<String> recommended, Attribute... attributes) {
        ELEMENTS.put(name, new Element(name, title, description, List.of(attributes), recommended));
    }

    private static void e(String name, String title, String description, Attribute... attributes) {
        e(name, title, description, List.of(), attributes);
    }

    private static final Attribute HREF = a("href", "The URL the link points to (a file, a web address, or #id on this page)");
    private static final Attribute TARGET = a("target", "Where the link opens", "_self", "_blank", "_parent", "_top");
    private static final Attribute REL = a("rel", "How the target relates to this page", "stylesheet", "icon", "noopener",
            "noreferrer", "nofollow", "alternate", "canonical", "preload", "prev", "next", "help", "license", "author");
    private static final Attribute SRC = a("src", "The URL of the resource");
    private static final Attribute WIDTH = a("width", "Width in CSS pixels");
    private static final Attribute HEIGHT = a("height", "Height in CSS pixels");
    private static final Attribute NAME = a("name", "The name under which the value is sent");
    private static final Attribute TYPE_SCRIPT = a("type", "Kind of script", "module", "text/javascript", "importmap");
    private static final Attribute LOADING = a("loading", "When to load", "lazy", "eager");
    private static final Attribute DISABLED = b("disabled", "The control cannot be used and its value is not sent");
    private static final Attribute REQUIRED = b("required", "A value must be given before the form is sent");
    private static final Attribute FORM = a("form", "The id of the form it belongs to (when outside it)");

    static {
        GLOBAL.put("id", a("id", "A unique name of the element on the page (for #links, labels, CSS and scripts)"));
        GLOBAL.put("class", a("class", "CSS classes, separated by spaces"));
        GLOBAL.put("style", a("style", "Inline CSS declarations"));
        GLOBAL.put("title", a("title", "Advisory text, shown as a tooltip"));
        GLOBAL.put("lang", a("lang", "Language of the content (BCP 47, e.g. en, de-AT)"));
        GLOBAL.put("dir", a("dir", "Text direction", "ltr", "rtl", "auto"));
        GLOBAL.put("hidden", a("hidden", "Not shown", "", "until-found"));
        GLOBAL.put("tabindex", a("tabindex", "Order in keyboard navigation (-1: focusable by script only)"));
        GLOBAL.put("role", a("role", "ARIA role for assistive technology", "button", "navigation", "main", "banner",
                "contentinfo", "complementary", "dialog", "alert", "region", "search", "tab", "tablist", "tabpanel",
                "presentation", "none", "img", "link", "list", "listitem"));
        GLOBAL.put("aria-label", a("aria-label", "Accessible name, when no visible text names the element"));
        GLOBAL.put("aria-labelledby", a("aria-labelledby", "The ids of the elements that name this one"));
        GLOBAL.put("aria-describedby", a("aria-describedby", "The ids of the elements that describe this one"));
        GLOBAL.put("aria-hidden", a("aria-hidden", "Hidden from assistive technology", "true", "false"));
        GLOBAL.put("contenteditable", a("contenteditable", "Whether the user can edit the content", "true", "false",
                "plaintext-only"));
        GLOBAL.put("draggable", a("draggable", "Whether the element can be dragged", "true", "false"));
        GLOBAL.put("translate", a("translate", "Whether the content is translated", "yes", "no"));
        GLOBAL.put("spellcheck", a("spellcheck", "Whether spelling is checked", "true", "false"));
        GLOBAL.put("accesskey", a("accesskey", "Keyboard shortcut to focus or activate the element"));
        GLOBAL.put("popover", a("popover", "Makes the element a popover", "auto", "manual", "hint"));
        GLOBAL.put("inert", b("inert", "The element and its content cannot be focused or clicked"));

        // document
        e("html", "Document root", "The root of an HTML document.", List.of("lang"),
                a("lang", "Language of the page (BCP 47) - screen readers and translators need it"));
        e("head", "Document head", "Metadata: title, character set, styles, scripts.");
        e("title", "Document title", "The page title shown in the browser tab and search results.");
        e("meta", "Metadata", "Metadata about the page: character set, viewport, description …",
                a("charset", "Character encoding of the page", "utf-8"),
                a("name", "Kind of metadata", "viewport", "description", "author", "keywords", "generator",
                        "robots", "theme-color", "color-scheme", "referrer"),
                a("content", "The value of the metadata named by name or http-equiv"),
                a("http-equiv", "Pragma directive", "content-type", "content-security-policy", "refresh",
                        "default-style", "x-ua-compatible"));
        e("link", "External resource link", "Links a stylesheet, icon or other resource.", List.of("rel", "href"),
                REL, HREF, a("type", "MIME type of the resource"), a("media", "Media query the resource applies to"),
                a("as", "Kind of a preloaded resource", "style", "script", "font", "image", "fetch", "document"),
                a("crossorigin", "CORS mode", "anonymous", "use-credentials"), a("integrity", "Subresource integrity hash"),
                a("sizes", "Icon sizes"));
        e("style", "Style sheet", "CSS rules for this page.", a("media", "Media query the rules apply to"));
        e("script", "Script", "A script, inline or loaded from src.", SRC, TYPE_SCRIPT,
                b("async", "Runs as soon as it is loaded"), b("defer", "Runs after the page is parsed"),
                a("crossorigin", "CORS mode", "anonymous", "use-credentials"), a("integrity", "Subresource integrity hash"),
                b("nomodule", "Runs only in browsers without module support"));
        e("noscript", "No-script content", "Content shown when scripts are off.");
        e("base", "Base URL", "The base URL for the relative URLs of the page.", HREF, TARGET);
        e("body", "Document body", "The content of the page.");
        // sections
        e("header", "Header", "Introductory content of the page or a section.");
        e("footer", "Footer", "Footer of the page or a section.");
        e("main", "Main content", "The main content of the page (once per page).");
        e("nav", "Navigation", "A section with navigation links.", List.of("aria-label"));
        e("section", "Section", "A thematic section, normally with a heading.");
        e("article", "Article", "Self-contained content (a post, a news item).");
        e("aside", "Aside", "Content loosely related to the content around it.");
        e("address", "Contact information", "Contact information for the page or an article.");
        for (int level = 1; level <= 6; level++) {
            e("h" + level, "Heading " + level, "A heading of level " + level
                    + (level == 1 ? " - normally once per page." : " - should follow a heading of level " + (level - 1) + " or higher."));
        }
        e("hgroup", "Heading group", "A heading with its subtitles.");
        // text
        e("p", "Paragraph", "A paragraph of text.");
        e("div", "Division", "A generic block container (for styling and layout).");
        e("span", "Span", "A generic inline container (for styling).");
        e("br", "Line break", "A line break inside text.");
        e("hr", "Thematic break", "A change of topic (drawn as a horizontal rule).");
        e("pre", "Preformatted text", "Text shown as written, in a monospace font.");
        e("blockquote", "Block quotation", "A quotation from another source.", a("cite", "URL of the source"));
        e("q", "Inline quotation", "A short quotation.", a("cite", "URL of the source"));
        e("ol", "Ordered list", "A numbered list.", a("start", "First number"), b("reversed", "Counts down"),
                a("type", "Kind of numbering", "1", "a", "A", "i", "I"));
        e("ul", "Unordered list", "A bulleted list.");
        e("li", "List item", "An item of a list.", a("value", "Number of this item (in ol)"));
        e("dl", "Description list", "Terms with their descriptions.");
        e("dt", "Term", "A term of a description list.");
        e("dd", "Description", "The description of the term before it.");
        e("figure", "Figure", "A self-contained figure (image, diagram, code) with an optional caption.");
        e("figcaption", "Figure caption", "The caption of a figure.");
        e("a", "Link", "A hyperlink.", List.of("href"), HREF, TARGET, REL, b("download", "Download instead of opening"),
                a("hreflang", "Language of the target"), a("type", "MIME type of the target"),
                a("referrerpolicy", "Referrer sent", "no-referrer", "origin", "same-origin", "strict-origin",
                        "strict-origin-when-cross-origin", "unsafe-url"));
        e("em", "Emphasis", "Stressed text.");
        e("strong", "Strong importance", "Important text.");
        e("b", "Bring attention", "Text drawn to attention without extra importance (bold).");
        e("i", "Idiomatic text", "Text in a different voice or mood (italic).");
        e("u", "Unarticulated annotation", "Text with a non-textual annotation (underlined).");
        e("s", "Strikethrough", "Text that is no longer accurate.");
        e("small", "Side comment", "Fine print, side comments.");
        e("mark", "Mark", "Highlighted text.");
        e("code", "Code", "A fragment of computer code.");
        e("kbd", "Keyboard input", "Text the user enters.");
        e("samp", "Sample output", "Output of a program.");
        e("var", "Variable", "A variable in a formula or program.");
        e("sub", "Subscript", "Subscript text.");
        e("sup", "Superscript", "Superscript text.");
        e("abbr", "Abbreviation", "An abbreviation; title gives the full form.", List.of("title"));
        e("time", "Time", "A date or time, machine-readable in datetime.", a("datetime", "The date/time as ISO 8601"));
        e("data", "Data", "Content with a machine-readable value.", a("value", "Machine-readable value"));
        e("cite", "Title of a work", "The title of a creative work.");
        e("dfn", "Definition", "The term being defined.");
        e("ins", "Insertion", "Text added to the document.", a("cite", "URL explaining the change"), a("datetime", "When"));
        e("del", "Deletion", "Text removed from the document.", a("cite", "URL explaining the change"), a("datetime", "When"));
        e("details", "Disclosure", "A widget that shows its content when opened.", b("open", "Shown open"),
                a("name", "Group: only one details of the same name is open"));
        e("summary", "Summary", "The visible label of a details element.");
        e("dialog", "Dialog", "A dialog box.", b("open", "Shown"), a("closedby", "How it can be closed", "any", "closerequest", "none"));
        e("template", "Template", "Content not rendered, used by scripts.");
        e("slot", "Slot", "A placeholder in a web component.", NAME);
        // embedded
        e("img", "Image", "An image.", List.of("src", "alt"), SRC,
                a("alt", "Text alternative: what the image shows (empty for decoration only)"),
                a("srcset", "Image candidates for different sizes or densities"), a("sizes", "Displayed sizes for srcset"),
                WIDTH, HEIGHT, LOADING, a("decoding", "Decoding hint", "async", "sync", "auto"),
                a("fetchpriority", "Loading priority", "high", "low", "auto"), a("usemap", "Name of an image map (#name)"),
                b("ismap", "Server-side image map"), a("crossorigin", "CORS mode", "anonymous", "use-credentials"));
        e("picture", "Picture", "An image with alternative sources.");
        e("source", "Media source", "An alternative source of a picture, video or audio.", SRC,
                a("srcset", "Image candidates"), a("type", "MIME type"), a("media", "Media query"), a("sizes", "Sizes"));
        e("video", "Video", "A video player.", List.of("src"), SRC, a("poster", "Image shown before playing"),
                b("controls", "Shows the controls"), b("autoplay", "Starts at once"), b("loop", "Repeats"),
                b("muted", "Without sound"), b("playsinline", "Plays inline on phones"),
                a("preload", "What to load in advance", "none", "metadata", "auto"), WIDTH, HEIGHT);
        e("audio", "Audio", "A sound player.", SRC, b("controls", "Shows the controls"), b("autoplay", "Starts at once"),
                b("loop", "Repeats"), b("muted", "Without sound"), a("preload", "What to load in advance", "none", "metadata", "auto"));
        e("track", "Text track", "Subtitles or captions of a video.", SRC,
                a("kind", "Kind of track", "subtitles", "captions", "descriptions", "chapters", "metadata"),
                a("srclang", "Language"), a("label", "Name shown to the user"), b("default", "On by default"));
        e("iframe", "Inline frame", "Another page embedded in this one.", List.of("src", "title"), SRC,
                a("title", "What the frame shows (for screen readers)"), a("srcdoc", "HTML shown in the frame"),
                a("sandbox", "Restrictions"), a("allow", "Permissions policy"), LOADING, WIDTH, HEIGHT,
                a("referrerpolicy", "Referrer sent"));
        e("embed", "Embedded content", "External content (a plug-in).", SRC, a("type", "MIME type"), WIDTH, HEIGHT);
        e("object", "Object", "An external resource.", a("data", "URL of the resource"), a("type", "MIME type"), NAME,
                WIDTH, HEIGHT);
        e("canvas", "Canvas", "A drawing surface for scripts.", WIDTH, HEIGHT);
        e("svg", "SVG drawing", "An inline SVG graphic.");
        e("math", "MathML formula", "An inline formula.");
        e("map", "Image map", "Clickable areas of an image.", NAME);
        e("area", "Image map area", "A clickable area.", List.of("alt"), HREF, a("alt", "Text alternative"),
                a("shape", "Shape", "rect", "circle", "poly", "default"), a("coords", "Coordinates"), TARGET);
        // tables
        e("table", "Table", "Tabular data.");
        e("caption", "Table caption", "The title of a table.");
        e("thead", "Table head", "The header rows of a table.");
        e("tbody", "Table body", "The body rows of a table (added by the parser when missing).");
        e("tfoot", "Table foot", "The footer rows of a table.");
        e("tr", "Table row", "A row of a table.");
        e("th", "Header cell", "A header cell.", a("scope", "Which cells it heads", "col", "row", "colgroup", "rowgroup"),
                a("colspan", "Number of columns it spans"), a("rowspan", "Number of rows it spans"),
                a("headers", "The ids of the header cells for this cell"), a("abbr", "Short form of the header"));
        e("td", "Data cell", "A data cell.", a("colspan", "Number of columns it spans"),
                a("rowspan", "Number of rows it spans"), a("headers", "The ids of the header cells for this cell"));
        e("colgroup", "Column group", "A group of columns.", a("span", "Number of columns"));
        e("col", "Column", "A column of a column group.", a("span", "Number of columns"));
        // forms
        e("form", "Form", "A form whose controls are sent together.", List.of("action"),
                a("action", "The URL the form is sent to"), a("method", "HTTP method", "get", "post", "dialog"),
                a("enctype", "Encoding of the data", "application/x-www-form-urlencoded", "multipart/form-data", "text/plain"),
                NAME, TARGET, b("novalidate", "Not validated before sending"),
                a("autocomplete", "Autofill", "on", "off"));
        e("label", "Label", "The caption of a form control.", List.of("for"),
                a("for", "The id of the control it labels"));
        e("input", "Input control", "A form control; type decides which.", List.of("type", "name"),
                a("type", "Kind of control", "text", "email", "password", "number", "tel", "url", "search", "date",
                        "time", "datetime-local", "month", "week", "color", "range", "checkbox", "radio", "file",
                        "hidden", "submit", "reset", "button", "image"),
                NAME, a("value", "The value"), a("placeholder", "Hint shown while empty"), REQUIRED, DISABLED,
                b("readonly", "Cannot be changed, but is sent"), b("checked", "Ticked (checkbox, radio)"),
                b("multiple", "Several values"), b("autofocus", "Focused when the page loads"),
                a("min", "Smallest value"), a("max", "Largest value"), a("step", "Granularity"),
                a("minlength", "Shortest length"), a("maxlength", "Longest length"), a("pattern", "Regular expression the value must match"),
                a("autocomplete", "Autofill hint", "on", "off", "name", "email", "username", "current-password",
                        "new-password", "tel", "street-address", "postal-code", "country", "one-time-code"),
                a("list", "The id of a datalist with suggestions"), a("accept", "File types (file inputs)"),
                a("inputmode", "Virtual keyboard", "none", "text", "decimal", "numeric", "tel", "search", "email", "url"),
                FORM, a("size", "Visible width in characters"));
        e("textarea", "Text area", "A multi-line text control.", List.of("name"), NAME, a("rows", "Visible lines"),
                a("cols", "Visible width in characters"), a("placeholder", "Hint shown while empty"), REQUIRED,
                DISABLED, b("readonly", "Cannot be changed"), a("maxlength", "Longest length"),
                a("wrap", "How lines are wrapped when sent", "soft", "hard"), FORM);
        e("select", "Select box", "A list of options to choose from.", List.of("name"), NAME,
                b("multiple", "Several options can be chosen"), REQUIRED, DISABLED, a("size", "Visible rows"), FORM);
        e("option", "Option", "An option of a select or datalist.", a("value", "The value sent"),
                b("selected", "Chosen at the start"), DISABLED, a("label", "Text shown"));
        e("optgroup", "Option group", "A group of options.", a("label", "Name of the group"), DISABLED);
        e("datalist", "Data list", "Suggestions for an input (list=\"id\").");
        e("button", "Button", "A button.", List.of("type"),
                a("type", "What it does (default submit inside a form)", "button", "submit", "reset"), NAME,
                a("value", "The value sent"), DISABLED, FORM, a("popovertarget", "The id of the popover it toggles"),
                a("formaction", "URL the form is sent to by this button"));
        e("fieldset", "Field set", "A group of form controls.", DISABLED, NAME, FORM);
        e("legend", "Legend", "The caption of a field set.");
        e("output", "Output", "The result of a calculation.", a("for", "The ids of the controls it depends on"), NAME, FORM);
        e("progress", "Progress bar", "Progress of a task.", a("value", "Current value"), a("max", "Largest value"));
        e("meter", "Meter", "A value within a known range.", a("value", "Current value"), a("min", "Smallest value"),
                a("max", "Largest value"), a("low", "Upper end of low"), a("high", "Lower end of high"), a("optimum", "Best value"));
        // obsolete
        e("font", "Font (obsolete)", "Obsolete in HTML5 - use CSS (font-family, color, font-size).");
        e("center", "Center (obsolete)", "Obsolete in HTML5 - use CSS (text-align, margin: auto).");
    }

    private HtmlCatalog() {
    }

    /** @return the element, or empty for an unknown one (custom elements, SVG parts) */
    public static Optional<Element> element(String name) {
        return Optional.ofNullable(name == null ? null : ELEMENTS.get(name.toLowerCase(java.util.Locale.ROOT)));
    }

    /** @return an attribute of the element or a global one ({@code data-*} and event handlers included) */
    public static Optional<Attribute> attribute(String element, String name) {
        String key = name.toLowerCase(java.util.Locale.ROOT);
        Optional<Attribute> own = element(element).flatMap(e -> e.attributes().stream().filter(a -> a.name().equals(key)).findFirst());
        if (own.isPresent()) {
            return own;
        }
        if (GLOBAL.containsKey(key)) {
            return Optional.of(GLOBAL.get(key));
        }
        if (key.startsWith("data-")) {
            return Optional.of(new Attribute(key, "Custom data for scripts and CSS", List.of(), false));
        }
        if (key.startsWith("on")) {
            return Optional.of(new Attribute(key, "Event handler script (runs only when scripts are allowed)", List.of(), false));
        }
        if (key.startsWith("aria-")) {
            return Optional.of(new Attribute(key, "ARIA state or property for assistive technology", List.of(), false));
        }
        return Optional.empty();
    }

    /** @return the global attributes */
    public static List<Attribute> globals() {
        return List.copyOf(GLOBAL.values());
    }
}
