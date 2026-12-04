// The Rocket web component <rego-editor>: an editor of Rego, JSON or text, with the colours of its tokens (see
// components/Editors.kt). The server writes its children: an element `.colours` with a `pre` of the coloured text, and a `textarea`
// with transparent text over it. At each key, the component writes the `pre` again with the tokens of the text, and it
// scrolls the `pre` with the `textarea`.
//
// The attribute `language` is `rego`, `json` or `text`. The attribute `errors` is the id of the element with the parse
// errors that the server gives after a pause in the typing. That element has the marks of the errors (data-marks,
// [[offset, message], ...]) and the hash of the text that has them (data-hash, as Java's String.hashCode). The
// component shows the marks only on the text that the server examined.
//
// The tokenizers are ports of the scanners of the server: RegoTokens (core) and jsonTokens (JsonTokens.kt). The test
// OpaColoursTest runs them in GraalJS, and compares their tokens with the tokens of the server.

import { rocket } from "./datastar.js";

const KEYWORDS = new Set(["as", "default", "else", "false", "import", "package", "not", "null", "true", "with", "some", "in", "every", "contains", "if"]);
// A longer symbol comes before its prefix, as in OPERATOR_TOKENS of the server.
const SYMBOLS = [":=", "==", "!=", ">=", "<=", ":", "=", ">", "<", "+", "-", "*", "/", "%", "&", "|", ".", ";", ",", "[", "]", "{", "}", "(", ")"];
const PUNCTUATION = new Set([":", ".", ";", ",", "[", "]", "{", "}", "(", ")"]);
const SPACE = new Set([" ", "\t", "\r", "\n"]);

const isIdentStart = (c) => c === "_" || (c >= "a" && c <= "z") || (c >= "A" && c <= "Z");
// Kotlin's Char.isDigit: a decimal digit of any script.
const isIdentPart = (c) => isIdentStart(c) || /\p{Nd}/u.test(c);
const lineEnd = (s, i) => { const n = s.indexOf("\n", i); return n < 0 ? s.length : n; };

function numberEnd(s, start) {
    for (let i = start + 1; i < s.length; i++) {
        const d = s[i];
        if (!((d >= "0" && d <= "9") || d === "." || d === "e" || d === "E" || ((d === "+" || d === "-") && "eE".includes(s[i - 1])))) return i;
    }
    return s.length;
}

function closingQuote(s, i) {
    let j = i;
    while (j < s.length && s[j] !== '"' && s[j] !== "\n") j += s[j] === "\\" ? 2 : 1;
    return j < s.length && s[j] === '"' ? j : null;
}

/** The tokens of the Rego source: [{kind, start, end}], with the kinds of RegoTokenKind in lower case. */
export function regoTokens(source) {
    const tokens = [];
    const add = (kind, start, end) => {
        const to = Math.min(end, source.length);
        if (to > start) tokens.push({ kind, start, end: to });
        return to;
    };
    function code(from, nested) {
        let i = from;
        let depth = 0;
        while (i < source.length) {
            const c = source[i];
            const next = source[i + 1];
            if (SPACE.has(c)) i++;
            else if (nested && c === "}" && depth === 0) return i;
            else if (c === "#") i = add("comment", i, lineEnd(source, i));
            else if (c === '"') { const q = closingQuote(source, i + 1); i = add("string", i, q === null ? lineEnd(source, i) : q + 1); }
            else if (c === "`") { const q = source.indexOf("`", i + 1); i = add("string", i, q < 0 ? source.length : q + 1); }
            else if (c === "$" && (next === '"' || next === "`")) i = template(i);
            else if (isIdentStart(c)) {
                let end = i + 1;
                while (end < source.length && isIdentPart(source[end])) end++;
                i = add(KEYWORDS.has(source.substring(i, end)) ? "keyword" : "var", i, end);
            } else if (c >= "0" && c <= "9") i = add("number", i, numberEnd(source, i));
            else {
                const symbol = SYMBOLS.find((s) => source.startsWith(s, i));
                if (symbol === "{") depth++;
                if (symbol === "}") depth--;
                if (symbol === undefined) i = add("illegal", i, i + 1);
                else i = add(PUNCTUATION.has(symbol) ? "punctuation" : "operator", i, i + symbol.length);
            }
        }
        return i;
    }
    function template(start) {
        const close = source[start + 1];
        let part = start;
        let i = start + 2;
        while (i < source.length) {
            const c = source[i];
            if (c === close) return add("string", part, i + 1);
            else if (c === "\n" && close === '"') return add("string", part, i);
            else if (c === "\\" && close === '"') i += 2;
            else if (c === "\\" && source[i + 1] === "{") i += 2;
            else if (c === "{") {
                add("string", part, i + 1);
                const end = code(i + 1, true);
                if (end >= source.length) return end;
                part = end;
                i = end + 1;
            } else i++;
        }
        return add("string", part, source.length);
    }
    code(0, false);
    return tokens;
}

/** The tokens of a JSON text, as jsonTokens of the server gives them. It reads any text. */
export function jsonTokens(source) {
    const tokens = [];
    let i = 0;
    while (i < source.length) {
        const c = source[i];
        if (SPACE.has(c)) { i++; continue; }
        let end = i + 1;
        if (c === '"') {
            let j = i + 1;
            while (j < source.length && source[j] !== '"' && source[j] !== "\n") j += source[j] === "\\" ? 2 : 1;
            end = j < source.length && source[j] === '"' ? j + 1 : Math.min(j, source.length);
        } else if (c === "-" || (c >= "0" && c <= "9")) {
            while (end < source.length && "0123456789.eE+-".includes(source[end])) end++;
        } else if (/\p{L}/u.test(c)) {
            while (end < source.length && /\p{L}/u.test(source[end])) end++;
        }
        const text = source.substring(i, end);
        let kind = "illegal";
        if (c === '"') kind = "string";
        else if (c === "-" || (c >= "0" && c <= "9")) kind = "number";
        else if (text === "true" || text === "false" || text === "null") kind = "keyword";
        else if ("{}[]:,".includes(c)) kind = "punctuation";
        tokens.push({ kind, start: i, end });
        i = end;
    }
    return tokens;
}

/**
 * The spans of the text, as spans() of Colours.kt: the tokens, the text between them, and the marks of the errors. A
 * mark at the end of a line, or at the end of the text, is a space after the line.
 */
export function spans(text, tokens, marks) {
    const pieces = [];
    let i = 0;
    for (const token of tokens) {
        if (token.start > i) pieces.push({ kind: null, start: i, end: token.start });
        pieces.push(token);
        i = token.end;
    }
    if (i < text.length) pieces.push({ kind: null, start: i, end: text.length });
    const lineEnds = marks.filter(([at]) => at >= text.length || text[at] === "\n");
    const inLines = marks.filter(([at]) => !(at >= text.length || text[at] === "\n"));
    const mark = (start, end) => { const m = inLines.find(([at]) => at >= start && at < end); return m ? m[1] : null; };
    const result = [];
    for (const piece of pieces) {
        let start = piece.start;
        for (const [at, error] of lineEnds.filter(([at]) => at >= piece.start && at < piece.end).sort((a, b) => a[0] - b[0])) {
            if (at > start) result.push({ text: text.substring(start, at), kind: piece.kind, error: mark(start, at) });
            result.push({ text: " ", kind: null, error });
            start = at;
        }
        result.push({ text: text.substring(start, piece.end), kind: piece.kind, error: mark(start, piece.end) });
    }
    const last = lineEnds.find(([at]) => at >= text.length);
    if (last) result.push({ text: " ", kind: null, error: last[1] });
    return result;
}

/** Java's String.hashCode of the text, as the server writes it in data-hash. */
const hash = (text) => { let h = 0; for (let i = 0; i < text.length; i++) h = (Math.imul(31, h) + text.charCodeAt(i)) | 0; return h; };

const escape = (text) => text.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

/** Writes the [pre] again with the colours of the text of the [textarea] in the [language], and the marks of the [errors]. */
function colour(textarea, pre, errors, language) {
    const text = textarea.value;
    const marks = errors && Number(errors.dataset.hash) === hash(text) ? JSON.parse(errors.dataset.marks || "[]") : [];
    const tokens = language === "json" ? jsonTokens(text) : language === "text" ? [] : regoTokens(text);
    pre.innerHTML = spans(text, tokens, marks).map((span) => {
        const classes = [span.kind && `tok-${span.kind}`, span.error !== null && "tok-error"].filter(Boolean);
        if (classes.length === 0) return escape(span.text);
        const title = span.error !== null ? ` title="${escape(span.error)}"` : "";
        return `<span class="${classes.join(" ")}"${title}>${escape(span.text)}</span>`;
    }).join("") + "\n";
}

rocket("rego-editor", {
    mode: "light",
    props: ({ string, oneOf }) => ({ language: oneOf("rego", "json", "text"), errors: string }),
    setup({ host, props, cleanup }) {
        // A patch of the server can replace the children, so the component finds them at each event.
        const textarea = () => host.querySelector("textarea");
        const pre = () => host.querySelector(".colours pre");
        const update = () => {
            if (textarea() && pre()) colour(textarea(), pre(), document.getElementById(props.errors), props.language);
        };
        // A scroll event does not bubble, so the component listens in the capture phase.
        const scroll = (event) => {
            const colours = host.querySelector(".colours");
            if (event.target !== textarea() || !colours) return;
            colours.scrollTop = event.target.scrollTop;
            colours.scrollLeft = event.target.scrollLeft;
        };
        host.addEventListener("input", update);
        host.addEventListener("scroll", scroll, true);
        // A patch of the errors brings their marks.
        const marks = new MutationObserver((changes) => {
            if (changes.some((change) => change.target.id === props.errors)) update();
        });
        marks.observe(document, { subtree: true, attributes: true, attributeFilter: ["data-marks", "data-hash"] });
        cleanup(() => {
            host.removeEventListener("input", update);
            host.removeEventListener("scroll", scroll, true);
            marks.disconnect();
        });
    },
});
