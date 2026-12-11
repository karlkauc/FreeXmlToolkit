package org.fxt.freexmltoolkit.service.query;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * The structure of an XQuery (or XPath) text for the Properties pane, read lexically - without a
 * compiler, so a query that does not compile still has one: the prolog (version, module
 * namespace, namespaces, imports, options, global variables, functions with their parameters,
 * types and xqDoc comments), the variable bindings of the body ({@code for}, {@code let},
 * {@code at}, {@code count}, quantifiers, {@code case}, window variables) with an approximate
 * scope, the variable references and function calls (with their arity), and the direct element
 * constructors. Comments, string literals and the text of constructors are skipped; enclosed
 * expressions in constructors are read as code.
 */
public final class XQueryIndex {

    /** Kinds of what lies at a text position. */
    public enum Kind { VERSION, MODULE, NAMESPACE, IMPORT, OPTION, VARIABLE, FUNCTION, CALL, REFERENCE, KEYWORD, CONSTRUCTOR }

    /** A namespace binding: {@code declare namespace}, {@code module namespace} or an import's prefix. */
    public record Namespace(String prefix, String uri, String source, int line) {
    }

    /** {@code import module} / {@code import schema} with its location hints. */
    public record Import(String kind, String prefix, String uri, List<String> locations, int line, int start, int end) {
    }

    /**
     * A variable binding.
     *
     * @param binder     {@code declare} (global), {@code param}, {@code for}, {@code let}, {@code at},
     *                   {@code count}, {@code some}, {@code every}, {@code case}, {@code window}
     * @param scopeStart first offset where the variable is visible
     * @param scopeEnd   offset after its scope (the end of the text for a global variable)
     */
    public record Variable(String name, String binder, String type, boolean external, String doc, int line,
                           int start, int end, int scopeStart, int scopeEnd) {

        public boolean global() {
            return binder.equals("declare");
        }
    }

    /** A parameter of a function. */
    public record Param(String name, String type) {
    }

    /** A declared function; {@code bodyStart}/{@code bodyEnd} are -1 for an external one. */
    public record Function(String name, List<Param> params, String returnType, List<String> annotations, String doc,
                           int line, int start, int nameStart, int nameEnd, int bodyStart, int bodyEnd) {

        public int arity() {
            return params.size();
        }

        /** @return {@code name#arity} */
        public String key() {
            return name + "#" + params.size();
        }

        /** @return {@code name($a as T, $b) as R} */
        public String signature() {
            StringBuilder s = new StringBuilder(name).append('(');
            for (int i = 0; i < params.size(); i++) {
                Param p = params.get(i);
                s.append(i == 0 ? "" : ", ").append('$').append(p.name());
                if (p.type() != null) {
                    s.append(" as ").append(p.type());
                }
            }
            s.append(')');
            if (returnType != null) {
                s.append(" as ").append(returnType);
            }
            return s.toString();
        }
    }

    /** A function call, or a named function reference ({@code name#2}, {@code reference} true). */
    public record Call(String name, int arity, boolean reference, int line, int start, int end) {

        public String key() {
            return name + "#" + arity;
        }
    }

    /** A variable reference {@code $name}. */
    public record Reference(String name, int line, int start, int end) {
    }

    /** A direct element constructor: its name, the range of the whole element and of the name. */
    public record Constructor(String name, int line, int start, int end, int nameStart, int nameEnd) {
    }

    /** An option declaration. */
    public record Option(String name, String value, int line) {
    }

    /** What lies at an offset: its kind and the object it is (a declaration, a call, a keyword …). */
    public record Hit(Kind kind, Object item, String text, int start, int end) {
    }

    private enum T { NAME, VAR, STRING, NUMBER, SYMBOL }

    private record Token(T type, String text, int start, int end) {
    }

    /** A region of the text and what it covers (prolog statements). */
    private record Region(Kind kind, Object item, int start, int end) {
    }

    private static final Set<String> NOT_CALLS = Set.of("if", "typeswitch", "switch", "element", "attribute", "node",
            "text", "comment", "processing-instruction", "document-node", "schema-element", "schema-attribute", "item",
            "empty-sequence", "function", "map", "array", "namespace-node", "return", "satisfies", "and", "or", "div",
            "idiv", "mod", "union", "intersect", "except", "to", "eq", "ne", "lt", "le", "gt", "ge", "is", "instance",
            "treat", "castable", "cast", "where", "in", "else", "then", "ordered", "unordered", "validate", "document",
            "namespace", "catch", "try", "as", "of", "at", "external", "variable", "updating", "copy", "modify",
            "declare");
    /** Words after which an expression starts (a following {@code <} opens a constructor). */
    private static final Set<String> EXPRESSION_STARTERS = Set.of("return", "then", "else", "satisfies", "in", "and",
            "or", "div", "idiv", "mod", "to", "eq", "ne", "lt", "le", "gt", "ge", "is", "union", "intersect", "except",
            "where", "by", "default", "case", "external", "ascending", "descending", "collation", "greatest", "least",
            "select", "modify", "into", "with");
    private static final Set<String> BINDERS = Set.of("for", "let", "at", "count", "some", "every", "start", "end",
            "previous", "next");
    /** Keywords the pane explains. */
    public static final Set<String> CLAUSE_KEYWORDS = Set.of("for", "let", "where", "order", "group", "return",
            "count", "some", "every", "satisfies", "if", "then", "else", "switch", "typeswitch", "case", "default",
            "try", "catch", "window", "tumbling", "sliding", "stable", "ascending", "descending", "allowing", "empty",
            "instance", "treat", "cast", "castable", "declare", "import", "module", "namespace", "function", "variable",
            "external");

    private final String text;
    private final int[] lineStarts;
    private final List<Token> tokens = new ArrayList<>();
    private final List<int[]> docComments = new ArrayList<>(); // {start, end}
    private final List<int[]> codeRegions = new ArrayList<>(); // enclosed expressions inside constructors
    private final List<Constructor> constructors = new ArrayList<>();
    private final List<Region> regions = new ArrayList<>();
    private final List<Namespace> namespaces = new ArrayList<>();
    private final List<Import> imports = new ArrayList<>();
    private final List<Option> options = new ArrayList<>();
    private final List<Variable> variables = new ArrayList<>();
    private final List<Function> functions = new ArrayList<>();
    private final List<Call> calls = new ArrayList<>();
    private final List<Reference> references = new ArrayList<>();
    /** Token index → the variable it binds (index into {@link #variables}). */
    private final java.util.Map<Integer, Integer> bindingTokens = new java.util.HashMap<>();
    /** Token index → the call it names. */
    private final java.util.Map<Integer, Integer> callTokens = new java.util.HashMap<>();
    private String version;
    private String versionEncoding;
    private int versionLine;
    private Namespace module;
    private int prologEnd;

    private XQueryIndex(String text) {
        this.text = text;
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * The index last built: the Inspector asks for it on every caret move, and building it for a
     * document with thousands of declarations takes long enough to stall the UI.
     */
    private static volatile XQueryIndex last;

    /** @return the index of a query text (the previous one again when the text did not change) */
    public static XQueryIndex of(String text) {
        String source = text == null ? "" : text;
        XQueryIndex cached = last;
        if (cached != null && cached.text.length() == source.length() && cached.text.equals(source)) {
            return cached;
        }
        XQueryIndex index = build(source);
        last = index;
        return index;
    }

    private static XQueryIndex build(String text) {
        XQueryIndex index = new XQueryIndex(text);
        try {
            index.lex();
        } catch (RuntimeException e) {
            // keep what was read
        }
        try {
            index.analyse();
        } catch (RuntimeException e) {
            // keep what was found
        }
        return index;
    }

    // ----- results -----------------------------------------------------------------------------

    /** @return the declared version ({@code xquery version "3.1"}), or {@code null} */
    public String version() {
        return version;
    }

    public int versionLine() {
        return versionLine;
    }

    /** @return the encoding of the version declaration, or {@code null} */
    public String encoding() {
        return versionEncoding;
    }

    /** @return the module namespace of a library module, or {@code null} for a main module */
    public Namespace module() {
        return module;
    }

    public boolean library() {
        return module != null;
    }

    public List<Namespace> namespaces() {
        return List.copyOf(namespaces);
    }

    public List<Import> imports() {
        return List.copyOf(imports);
    }

    public List<Option> options() {
        return List.copyOf(options);
    }

    /** @return all variable bindings, global ones first in document order */
    public List<Variable> variables() {
        return List.copyOf(variables);
    }

    public List<Variable> globals() {
        return variables.stream().filter(Variable::global).toList();
    }

    public List<Function> functions() {
        return List.copyOf(functions);
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    public List<Reference> references() {
        return List.copyOf(references);
    }

    public List<Constructor> constructors() {
        return List.copyOf(constructors);
    }

    /** @return the offset where the query body starts (after the prolog) */
    public int prologEnd() {
        return prologEnd;
    }

    /** @return the offset of the first character of the query body after the prolog, or -1 without a body */
    public int bodyStart() {
        for (int i = prologEnd; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    /** @return the 1-based line of an offset */
    public int lineOf(int offset) {
        int lo = 0;
        int hi = lineStarts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (lineStarts[mid] <= offset) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo + 1;
    }

    /** @return the 1-based column of an offset */
    public int columnOf(int offset) {
        return offset - lineStarts[lineOf(offset) - 1] + 1;
    }

    /** @return the variable a reference means (the innermost binding in scope, else a global), or {@code null} */
    public Variable declarationOf(Reference ref) {
        Variable best = null;
        for (Variable v : variables) {
            if (!v.name().equals(ref.name())) {
                continue;
            }
            boolean inScope = v.global() || (ref.start() >= v.scopeStart() && ref.start() < v.scopeEnd());
            if (inScope && (best == null || (best.global() && !v.global())
                    || (!v.global() && !best.global() && v.start() > best.start()))) {
                best = v;
            }
        }
        return best;
    }

    /** @return the references that mean {@code variable} */
    public List<Reference> usesOf(Variable variable) {
        return references.stream().filter(r -> declarationOf(r) == variable).toList();
    }

    /** @return the declared functions with that name (any arity) */
    public List<Function> functionsNamed(String name) {
        return functions.stream().filter(f -> f.name().equals(name)).toList();
    }

    /** @return the function a call means, or {@code null} (a built-in or an imported one) */
    public Function declarationOf(Call call) {
        return functions.stream().filter(f -> f.name().equals(call.name()) && f.arity() == call.arity()).findFirst()
                .orElse(null);
    }

    /** @return the calls (and named references) of a declared function */
    public List<Call> callsOf(Function function) {
        return calls.stream().filter(c -> c.name().equals(function.name()) && c.arity() == function.arity()).toList();
    }

    /** @return the function whose body contains the offset, or {@code null} */
    public Function functionAt(int offset) {
        return functions.stream().filter(f -> f.bodyStart() >= 0 && offset > f.bodyStart() && offset < f.bodyEnd())
                .findFirst().orElse(null);
    }

    /** @return the namespace URI bound to a prefix in the prolog, or {@code null} */
    public String namespaceOf(String prefix) {
        return namespaces.stream().filter(n -> n.prefix().equals(prefix)).map(Namespace::uri).findFirst().orElse(null);
    }

    /**
     * @return what lies at the offset: a variable binding or reference, a function declaration or
     *         call, a clause keyword, a prolog declaration, an element constructor; inside a function
     *         body on nothing in particular the function itself; {@code null} elsewhere
     */
    public Hit at(int offset) {
        Token token = tokenAt(offset);
        if (token != null) {
            int index = tokens.indexOf(token);
            if (token.type() == T.VAR) {
                Integer binding = bindingTokens.get(index);
                if (binding != null) {
                    Variable v = variables.get(binding);
                    return new Hit(Kind.VARIABLE, v, token.text(), token.start(), token.end());
                }
                Reference ref = references.stream().filter(r -> r.start() == token.start()).findFirst().orElse(null);
                if (ref != null) {
                    return new Hit(Kind.REFERENCE, ref, token.text(), token.start(), token.end());
                }
            }
            if (token.type() == T.NAME) {
                Integer call = callTokens.get(index);
                if (call != null) {
                    Call c = calls.get(call);
                    return new Hit(Kind.CALL, c, token.text(), token.start(), token.end());
                }
                for (Function f : functions) {
                    if (token.start() == f.nameStart()) {
                        return new Hit(Kind.FUNCTION, f, token.text(), token.start(), token.end());
                    }
                }
            }
        }
        for (Region r : regions) {
            if (offset >= r.start() && offset <= r.end()) {
                return new Hit(r.kind(), r.item(), null, r.start(), r.end());
            }
        }
        Constructor constructor = innermostConstructor(offset);
        if (constructor != null) {
            return new Hit(Kind.CONSTRUCTOR, constructor, constructor.name(), constructor.start(), constructor.end());
        }
        if (token != null && token.type() == T.NAME && CLAUSE_KEYWORDS.contains(token.text())) {
            return new Hit(Kind.KEYWORD, keywordOf(tokens.indexOf(token)), token.text(), token.start(), token.end());
        }
        Function in = functionAt(offset);
        if (in != null) {
            return new Hit(Kind.FUNCTION, in, in.name(), in.start(), in.bodyEnd());
        }
        return null;
    }

    /** {@code order} → {@code order by}, {@code group} → {@code group by}, {@code allowing} → {@code allowing empty}. */
    private String keywordOf(int index) {
        String word = tokens.get(index).text();
        String next = index + 1 < tokens.size() ? tokens.get(index + 1).text() : "";
        String previous = index > 0 ? tokens.get(index - 1).text() : "";
        return switch (word) {
            case "order", "group" -> next.equals("by") ? word + " by" : word;
            case "stable" -> "stable order by";
            case "allowing" -> "allowing empty";
            case "empty" -> previous.equals("allowing") ? "allowing empty" : "empty " + next;
            case "tumbling", "sliding" -> word + " window";
            case "instance" -> "instance of";
            case "treat", "cast", "castable" -> word + " as";
            default -> word;
        };
    }

    private Constructor innermostConstructor(int offset) {
        Constructor best = null;
        for (Constructor c : constructors) {
            if (offset >= c.start() && offset <= c.end() && (best == null || c.start() > best.start())) {
                best = c;
            }
        }
        if (best == null) {
            return null;
        }
        for (int[] region : codeRegions) {
            if (offset > region[0] && offset <= region[1] && region[0] > best.start()) {
                return null; // inside an enclosed expression of the constructor
            }
        }
        return best;
    }

    private Token tokenAt(int offset) {
        Token found = null;
        for (Token t : tokens) {
            if (t.start() > offset) {
                break;
            }
            if (offset >= t.start() && offset <= t.end() && (t.type() != T.SYMBOL || found == null)) {
                found = t;
                if (offset < t.end() && t.type() != T.SYMBOL) {
                    return t;
                }
            }
        }
        return found;
    }

    // ----- lexer -------------------------------------------------------------------------------

    private enum Mode { CODE, START_TAG, CONTENT, ATTRIBUTE }

    private static final class Frame {
        final Mode mode;
        final char quote;
        int constructor = -1; // index into constructors (START_TAG / CONTENT)
        int regionStart = -1; // CODE inside a constructor: index into codeRegions

        Frame(Mode mode, char quote) {
            this.mode = mode;
            this.quote = quote;
        }
    }

    private void lex() {
        Deque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(Mode.CODE, (char) 0));
        int n = text.length();
        int i = 0;
        while (i < n) {
            Frame top = stack.peek();
            char c = text.charAt(i);
            switch (top.mode) {
                case CODE -> {
                    if (Character.isWhitespace(c)) {
                        i++;
                    } else if (c == '(' && at(i + 1, ':')) {
                        int end = commentEnd(i);
                        if (at(i + 2, '~')) {
                            docComments.add(new int[]{i, end});
                        }
                        i = end;
                    } else if (c == '"' || c == '\'') {
                        int end = stringEnd(i, c);
                        tokens.add(new Token(T.STRING, text.substring(i + 1, Math.max(i + 1, end - 1)), i, end));
                        i = end;
                    } else if (c == '$') {
                        int end = nameEnd(i + 1);
                        tokens.add(new Token(T.VAR, text.substring(i + 1, end), i, end));
                        i = Math.max(end, i + 1);
                    } else if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(text.charAt(i + 1)))) {
                        int end = i;
                        while (end < n && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '.')) {
                            end++;
                        }
                        tokens.add(new Token(T.NUMBER, text.substring(i, end), i, end));
                        i = end;
                    } else if (c == 'Q' && at(i + 1, '{')) {
                        int close = text.indexOf('}', i);
                        int end = nameEnd(close < 0 ? n : close + 1);
                        tokens.add(new Token(T.NAME, text.substring(i, end), i, end));
                        i = end;
                    } else if (isNameStart(c)) {
                        int end = nameEnd(i);
                        tokens.add(new Token(T.NAME, text.substring(i, end), i, end));
                        i = end;
                    } else if (c == '<' && at(i + 1, '!') && text.startsWith("<!--", i)) {
                        int end = text.indexOf("-->", i);
                        i = end < 0 ? n : end + 3;
                    } else if (c == '<' && at(i + 1, '?') && !operandBefore()) {
                        int end = text.indexOf("?>", i);
                        i = end < 0 ? n : end + 2;
                    } else if (c == '<' && i + 1 < n && isNameStart(text.charAt(i + 1)) && !operandBefore()) {
                        i = openConstructor(stack, i);
                    } else if (c == '{') {
                        tokens.add(new Token(T.SYMBOL, "{", i, i + 1));
                        stack.push(new Frame(Mode.CODE, (char) 0));
                        i++;
                    } else if (c == '}') {
                        tokens.add(new Token(T.SYMBOL, "}", i, i + 1));
                        if (stack.size() > 1) {
                            Frame closed = stack.pop();
                            if (closed.regionStart >= 0) {
                                codeRegions.get(closed.regionStart)[1] = i;
                            }
                        }
                        i++;
                    } else if (c == ':' && at(i + 1, '=')) {
                        tokens.add(new Token(T.SYMBOL, ":=", i, i + 2));
                        i += 2;
                    } else {
                        tokens.add(new Token(T.SYMBOL, String.valueOf(c), i, i + 1));
                        i++;
                    }
                }
                case START_TAG -> {
                    if (c == '/' && at(i + 1, '>')) {
                        Frame done = stack.pop();
                        finishConstructor(done.constructor, i + 2);
                        i += 2;
                    } else if (c == '>') {
                        stack.pop();
                        Frame content = new Frame(Mode.CONTENT, (char) 0);
                        content.constructor = top.constructor;
                        stack.push(content);
                        i++;
                    } else if (c == '"' || c == '\'') {
                        stack.push(new Frame(Mode.ATTRIBUTE, c));
                        i++;
                    } else {
                        i++;
                    }
                }
                case ATTRIBUTE -> {
                    if (c == top.quote) {
                        if (at(i + 1, c)) {
                            i += 2;
                        } else {
                            stack.pop();
                            i++;
                        }
                    } else if (c == '{' && at(i + 1, '{')) {
                        i += 2;
                    } else if (c == '{') {
                        i = enclosed(stack, i);
                    } else {
                        i++;
                    }
                }
                case CONTENT -> {
                    if (c == '{' && at(i + 1, '{') || c == '}' && at(i + 1, '}')) {
                        i += 2;
                    } else if (c == '{') {
                        i = enclosed(stack, i);
                    } else if (c == '<' && text.startsWith("<!--", i)) {
                        int end = text.indexOf("-->", i);
                        i = end < 0 ? n : end + 3;
                    } else if (c == '<' && text.startsWith("<![CDATA[", i)) {
                        int end = text.indexOf("]]>", i);
                        i = end < 0 ? n : end + 3;
                    } else if (c == '<' && at(i + 1, '?')) {
                        int end = text.indexOf("?>", i);
                        i = end < 0 ? n : end + 2;
                    } else if (c == '<' && at(i + 1, '/')) {
                        int end = text.indexOf('>', i);
                        i = end < 0 ? n : end + 1;
                        Frame done = stack.pop();
                        finishConstructor(done.constructor, i);
                    } else if (c == '<' && i + 1 < n && isNameStart(text.charAt(i + 1))) {
                        i = openConstructor(stack, i);
                    } else {
                        i++;
                    }
                }
                default -> i++;
            }
        }
    }

    private int openConstructor(Deque<Frame> stack, int i) {
        int nameEnd = nameEnd(i + 1);
        String name = text.substring(i + 1, nameEnd);
        constructors.add(new Constructor(name, lineOf(i), i, text.length(), i + 1, nameEnd));
        Frame tag = new Frame(Mode.START_TAG, (char) 0);
        tag.constructor = constructors.size() - 1;
        stack.push(tag);
        // a constructor is an operand for what follows it
        tokens.add(new Token(T.SYMBOL, "<>", i, i + 1));
        return nameEnd;
    }

    private void finishConstructor(int index, int end) {
        if (index >= 0) {
            Constructor c = constructors.get(index);
            constructors.set(index, new Constructor(c.name(), c.line(), c.start(), end, c.nameStart(), c.nameEnd()));
        }
    }

    private int enclosed(Deque<Frame> stack, int i) {
        tokens.add(new Token(T.SYMBOL, "{", i, i + 1));
        Frame code = new Frame(Mode.CODE, (char) 0);
        codeRegions.add(new int[]{i, text.length()});
        code.regionStart = codeRegions.size() - 1;
        stack.push(code);
        return i + 1;
    }

    /** Whether the last token ends an operand (then {@code <} is a comparison). */
    private boolean operandBefore() {
        if (tokens.isEmpty()) {
            return false;
        }
        Token last = tokens.get(tokens.size() - 1);
        return switch (last.type()) {
            case VAR, STRING, NUMBER -> true;
            case NAME -> !EXPRESSION_STARTERS.contains(last.text());
            case SYMBOL -> last.text().equals(")") || last.text().equals("]") || last.text().equals("<>");
        };
    }

    private boolean at(int i, char c) {
        return i < text.length() && text.charAt(i) == c;
    }

    private int commentEnd(int start) {
        int depth = 0;
        int i = start;
        while (i < text.length() - 1) {
            if (text.charAt(i) == '(' && text.charAt(i + 1) == ':') {
                depth++;
                i += 2;
            } else if (text.charAt(i) == ':' && text.charAt(i + 1) == ')') {
                depth--;
                i += 2;
                if (depth == 0) {
                    return i;
                }
            } else {
                i++;
            }
        }
        return text.length();
    }

    private int stringEnd(int start, char quote) {
        int i = start + 1;
        while (i < text.length()) {
            if (text.charAt(i) == quote) {
                if (at(i + 1, quote)) {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        return text.length();
    }

    private static boolean isNameStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.';
    }

    /** End of an NCName or QName ({@code prefix:local}, not {@code :=}) starting at {@code i}. */
    private int nameEnd(int i) {
        int n = text.length();
        int end = i;
        while (end < n && isNameChar(text.charAt(end))) {
            end++;
        }
        if (end > i && end + 1 < n && text.charAt(end) == ':' && isNameStart(text.charAt(end + 1))) {
            end++;
            while (end < n && isNameChar(text.charAt(end))) {
                end++;
            }
        }
        return end;
    }

    // ----- analysis ----------------------------------------------------------------------------

    private Token tok(int i) {
        return i >= 0 && i < tokens.size() ? tokens.get(i) : null;
    }

    private boolean is(int i, String word) {
        Token t = tok(i);
        return t != null && t.text().equals(word) && (t.type() == T.NAME || t.type() == T.SYMBOL);
    }

    private void analyse() {
        int i = 0;
        // ----- prolog
        if (is(0, "xquery") && (is(1, "version") || is(1, "encoding"))) {
            int end = statementEnd(0);
            if (is(1, "version") && tok(2) != null && tok(2).type() == T.STRING) {
                version = tok(2).text();
            }
            for (int k = 1; k < end; k++) {
                if (is(k, "encoding") && tok(k + 1) != null && tok(k + 1).type() == T.STRING) {
                    versionEncoding = tok(k + 1).text();
                }
            }
            versionLine = lineOf(tokens.get(0).start());
            regions.add(new Region(Kind.VERSION, version, tokens.get(0).start(), endOffset(end)));
            i = end + 1;
        }
        prologEnd = 0;
        while (i < tokens.size()) {
            int end = statementEnd(i);
            Token first = tok(i);
            if (is(i, "module") && is(i + 1, "namespace")) {
                String prefix = text(i + 2);
                String uri = stringAfter(i + 3, end);
                module = new Namespace(prefix, uri, "module", lineOf(first.start()));
                namespaces.add(module);
                regions.add(new Region(Kind.MODULE, module, first.start(), endOffset(end)));
            } else if (is(i, "declare") && is(i + 1, "namespace")) {
                Namespace ns = new Namespace(text(i + 2), stringAfter(i + 3, end), "declare", lineOf(first.start()));
                namespaces.add(ns);
                regions.add(new Region(Kind.NAMESPACE, ns, first.start(), endOffset(end)));
            } else if (is(i, "declare") && is(i + 1, "default") && (is(i + 2, "element") || is(i + 2, "function"))) {
                Namespace ns = new Namespace("", stringAfter(i + 3, end), "default " + text(i + 2), lineOf(first.start()));
                regions.add(new Region(Kind.NAMESPACE, ns, first.start(), endOffset(end)));
            } else if (is(i, "import") && (is(i + 1, "module") || is(i + 1, "schema"))) {
                String prefix = null;
                int k = i + 2;
                if (is(k, "namespace")) {
                    prefix = text(k + 1);
                    k += 3; // namespace p =
                } else if (is(k, "default")) {
                    k += 3; // default element namespace
                }
                String uri = tok(k) != null && tok(k).type() == T.STRING ? tok(k).text() : null;
                List<String> locations = new ArrayList<>();
                for (int a = k; a < end; a++) {
                    if (is(a, "at")) {
                        for (int b = a + 1; b < end; b++) {
                            if (tok(b).type() == T.STRING) {
                                locations.add(tok(b).text());
                            }
                        }
                        break;
                    }
                }
                Import imp = new Import(text(i + 1), prefix, uri, List.copyOf(locations), lineOf(first.start()),
                        first.start(), endOffset(end));
                imports.add(imp);
                if (prefix != null) {
                    namespaces.add(new Namespace(prefix, uri, "import " + text(i + 1), imp.line()));
                }
                regions.add(new Region(Kind.IMPORT, imp, first.start(), endOffset(end)));
            } else if (is(i, "declare") && is(i + 1, "option")) {
                Option o = new Option(text(i + 2), stringAfter(i + 3, end), lineOf(first.start()));
                options.add(o);
                regions.add(new Region(Kind.OPTION, o, first.start(), endOffset(end)));
            } else if (is(i, "declare")) {
                int k = i + 1;
                List<String> annotations = new ArrayList<>();
                while (is(k, "%")) {
                    annotations.add(text(k + 1));
                    k += 2;
                    if (is(k, "(")) {
                        k = matching(k) + 1;
                    }
                }
                if (is(k, "variable") && tok(k + 1) != null && tok(k + 1).type() == T.VAR) {
                    declareVariable(i, k + 1, end);
                } else if (is(k, "function")) {
                    declareFunction(i, k + 1, end, annotations);
                }
                // declare boundary-space, context item, base-uri …: nothing to index
            } else {
                break; // the query body
            }
            i = end + 1;
            prologEnd = tok(end) != null ? tok(end).end() : text.length();
        }
        // ----- bindings, references, calls (whole text: function bodies and the query body)
        for (int k = 0; k < tokens.size(); k++) {
            Token t = tokens.get(k);
            if (t.type() == T.VAR && !bindingTokens.containsKey(k)) {
                if (isBinding(k)) {
                    bindLocal(k);
                } else {
                    references.add(new Reference(t.text(), lineOf(t.start()), t.start(), t.end()));
                }
            } else if (t.type() == T.NAME && is(k + 1, "(") && !NOT_CALLS.contains(t.text())
                    && !isDeclaredName(t) && !is(k - 1, "%") && !is(k - 1, "as") && !is(k - 1, "of")) {
                int close = matching(k + 1);
                calls.add(new Call(t.text(), arity(k + 1, close), false, lineOf(t.start()), t.start(), t.end()));
                callTokens.put(k, calls.size() - 1);
            } else if (t.type() == T.NAME && is(k + 1, "#") && tok(k + 2) != null && tok(k + 2).type() == T.NUMBER) {
                try {
                    calls.add(new Call(t.text(), Integer.parseInt(tok(k + 2).text()), true, lineOf(t.start()),
                            t.start(), t.end()));
                    callTokens.put(k, calls.size() - 1);
                } catch (NumberFormatException ignored) {
                    // not an arity
                }
            }
        }
    }

    private boolean isDeclaredName(Token t) {
        return functions.stream().anyMatch(f -> f.nameStart() == t.start());
    }

    /** A {@code $name} that binds: after for/let/at/count/some/every/window words, or before := / in / as. */
    private boolean isBinding(int k) {
        Token previous = tok(k - 1);
        if (previous != null && previous.type() == T.NAME && BINDERS.contains(previous.text())) {
            return true;
        }
        return is(k + 1, ":=") || is(k + 1, "in") || is(k + 1, "as");
    }

    private void bindLocal(int k) {
        Token t = tokens.get(k);
        Token previous = tok(k - 1);
        String binder;
        if (previous != null && previous.type() == T.NAME && BINDERS.contains(previous.text())) {
            binder = switch (previous.text()) {
                case "start", "end", "previous", "next" -> "window";
                default -> previous.text();
            };
        } else if (is(k + 1, ":=")) {
            binder = "let";
        } else if (is(k + 1, "in")) {
            binder = binderBefore(k);
        } else {
            binder = "case";
        }
        String type = is(k + 1, "as") ? typeText(k + 2, Set.of(":=", "in", ",", ")", "return", "at", "allowing")) : null;
        int scopeEnd = scopeEnd(k);
        variables.add(new Variable(t.text(), binder, type, false, null, lineOf(t.start()), t.start(), t.end(), t.end(),
                scopeEnd));
        bindingTokens.put(k, variables.size() - 1);
    }

    /** {@code for $a in x, $b in y}: the clause word the second binding belongs to. */
    private String binderBefore(int k) {
        int depth = 0;
        for (int j = k - 1; j >= 0; j--) {
            Token t = tokens.get(j);
            if (t.text().equals(")") || t.text().equals("]") || t.text().equals("}")) {
                depth++;
            } else if (t.text().equals("(") || t.text().equals("[") || t.text().equals("{")) {
                if (depth == 0) {
                    break;
                }
                depth--;
            } else if (depth == 0 && t.type() == T.NAME && Set.of("for", "some", "every", "let").contains(t.text())) {
                return t.text();
            }
        }
        return "for";
    }

    /** The offset where the scope of a local binding at token {@code k} ends: the end of its enclosing block. */
    private int scopeEnd(int k) {
        int depth = 0;
        for (int j = k + 1; j < tokens.size(); j++) {
            String s = tokens.get(j).text();
            if (tokens.get(j).type() != T.SYMBOL) {
                continue;
            }
            switch (s) {
                case "(", "[", "{" -> depth++;
                case ")", "]", "}" -> {
                    if (depth == 0) {
                        return tokens.get(j).start();
                    }
                    depth--;
                }
                case ";" -> {
                    if (depth == 0) {
                        return tokens.get(j).start();
                    }
                }
                default -> {
                    // nothing
                }
            }
        }
        return text.length();
    }

    private void declareVariable(int declare, int var, int end) {
        Token t = tokens.get(var);
        String type = is(var + 1, "as") ? typeText(var + 2, Set.of(":=", "external", ";")) : null;
        boolean external = false;
        for (int k = var + 1; k < end; k++) {
            if (is(k, "external")) {
                external = true;
                break;
            }
            if (is(k, ":=")) {
                break;
            }
        }
        variables.add(new Variable(t.text(), "declare", type, external, docBefore(declare), lineOf(t.start()),
                t.start(), t.end(), t.end(), text.length()));
        bindingTokens.put(var, variables.size() - 1);
        regions.add(new Region(Kind.VARIABLE, variables.get(variables.size() - 1), tokens.get(declare).start(),
                tokens.get(var).start() - 1));
    }

    private void declareFunction(int declare, int nameIndex, int end, List<String> annotations) {
        Token name = tok(nameIndex);
        if (name == null || name.type() != T.NAME || !is(nameIndex + 1, "(")) {
            return;
        }
        int close = matching(nameIndex + 1);
        List<Param> params = new ArrayList<>();
        List<Integer> paramTokens = new ArrayList<>();
        for (int k = nameIndex + 2; k < close; k++) {
            Token t = tokens.get(k);
            if (t.type() == T.VAR) {
                String type = is(k + 1, "as") ? typeText(k + 2, Set.of(",", ")")) : null;
                params.add(new Param(t.text(), type));
                paramTokens.add(k);
            }
        }
        String returnType = is(close + 1, "as") ? typeText(close + 2, Set.of("{", "external", ";")) : null;
        int bodyStart = -1;
        int bodyEnd = -1;
        for (int k = close + 1; k <= end && k < tokens.size(); k++) {
            if (is(k, "{")) {
                bodyStart = tokens.get(k).start();
                int m = matching(k);
                bodyEnd = tok(m) != null ? tok(m).start() : text.length();
                break;
            }
        }
        Function f = new Function(name.text(), List.copyOf(params), returnType, List.copyOf(annotations),
                docBefore(declare), lineOf(name.start()), tokens.get(declare).start(), name.start(), name.end(),
                bodyStart, bodyEnd);
        functions.add(f);
        for (int p = 0; p < paramTokens.size(); p++) {
            Token t = tokens.get(paramTokens.get(p));
            variables.add(new Variable(t.text(), "param", params.get(p).type(), false, null, lineOf(t.start()),
                    t.start(), t.end(), bodyStart < 0 ? t.end() : bodyStart, bodyEnd < 0 ? t.end() : bodyEnd));
            bindingTokens.put(paramTokens.get(p), variables.size() - 1);
        }
        // the header (declare … function name) belongs to the function; parameters are tokens of their own
        regions.add(new Region(Kind.FUNCTION, f, tokens.get(declare).start(), name.start() - 1));
    }

    /** The xqDoc comment right before a declaration, cleaned, or {@code null}. */
    private String docBefore(int declare) {
        int start = tokens.get(declare).start();
        int previousEnd = declare > 0 ? tokens.get(declare - 1).end() : 0;
        for (int d = docComments.size() - 1; d >= 0; d--) {
            int[] c = docComments.get(d);
            if (c[1] <= start && c[0] >= previousEnd) {
                if (!text.substring(c[1], start).isBlank()) {
                    return null;
                }
                String body = text.substring(c[0] + 3, Math.max(c[0] + 3, c[1] - 2));
                StringBuilder out = new StringBuilder();
                for (String line : body.split("\n")) {
                    String l = line.strip();
                    if (l.startsWith(":")) {
                        l = l.substring(1).strip();
                    }
                    if (!out.isEmpty() || !l.isEmpty()) {
                        out.append(l).append('\n');
                    }
                }
                return out.toString().strip();
            }
        }
        return null;
    }

    /** The source text of a sequence type from token {@code from} up to (not including) a stop word at depth 0. */
    private String typeText(int from, Set<String> stops) {
        int depth = 0;
        int last = -1;
        for (int k = from; k < tokens.size(); k++) {
            Token t = tokens.get(k);
            if (depth == 0 && stops.contains(t.text()) && (t.type() == T.SYMBOL || t.type() == T.NAME)) {
                break;
            }
            if (t.text().equals("(")) {
                depth++;
            } else if (t.text().equals(")")) {
                if (depth == 0) {
                    break;
                }
                depth--;
            }
            last = k;
        }
        return last < from ? null : text.substring(tokens.get(from).start(), tokens.get(last).end()).strip();
    }

    /** The index of the {@code ;} that ends a prolog statement (or the last token). */
    private int statementEnd(int from) {
        int depth = 0;
        for (int k = from; k < tokens.size(); k++) {
            String s = tokens.get(k).text();
            if (tokens.get(k).type() != T.SYMBOL) {
                continue;
            }
            if (s.equals("(") || s.equals("{") || s.equals("[")) {
                depth++;
            } else if (s.equals(")") || s.equals("}") || s.equals("]")) {
                depth--;
            } else if (s.equals(";") && depth <= 0) {
                return k;
            }
        }
        return tokens.size() - 1;
    }

    private int endOffset(int tokenIndex) {
        Token t = tok(tokenIndex);
        return t == null ? text.length() : t.end();
    }

    private String text(int index) {
        Token t = tok(index);
        return t == null ? null : t.text();
    }

    private String stringAfter(int from, int end) {
        for (int k = from; k <= end && k < tokens.size(); k++) {
            if (tokens.get(k).type() == T.STRING) {
                return tokens.get(k).text();
            }
        }
        return null;
    }

    /** The index of the bracket matching the one at {@code open}. */
    private int matching(int open) {
        String o = tokens.get(open).text();
        String c = o.equals("(") ? ")" : o.equals("{") ? "}" : "]";
        int depth = 0;
        for (int k = open; k < tokens.size(); k++) {
            Token t = tokens.get(k);
            if (t.type() != T.SYMBOL) {
                continue;
            }
            if (t.text().equals(o)) {
                depth++;
            } else if (t.text().equals(c)) {
                depth--;
                if (depth == 0) {
                    return k;
                }
            }
        }
        return tokens.size() - 1;
    }

    /** The number of arguments between {@code (} at {@code open} and {@code )} at {@code close}. */
    private int arity(int open, int close) {
        if (close == open + 1) {
            return 0;
        }
        int depth = 0;
        int count = 1;
        for (int k = open + 1; k < close; k++) {
            Token t = tokens.get(k);
            if (t.type() != T.SYMBOL) {
                continue;
            }
            switch (t.text()) {
                case "(", "[", "{" -> depth++;
                case ")", "]", "}" -> depth--;
                case "," -> {
                    if (depth == 0) {
                        count++;
                    }
                }
                default -> {
                    // nothing
                }
            }
        }
        return count;
    }
}
