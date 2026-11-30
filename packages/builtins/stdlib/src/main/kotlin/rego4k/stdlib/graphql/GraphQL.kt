package rego4k.stdlib.graphql

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.codepoints.cps
import rego4k.stdlib.codepoints.str

/**
 * GraphQL support for the `graphql.*` builtins. It follows github.com/vektah/gqlparser/v2, which OPA uses.
 * It has the same parse errors, the same AST shape and the core validation rules.
 * It serialises the AST in the way that OPA prunes it.
 */
internal object GraphQL {
    class GqlError(val msg: String, val line: Int, val col: Int) : Exception(msg) {
        override val message: String get() = "$msg in GraphQL string at location $line:$col"
    }

    // ================================================================== lexer

    enum class K(val s: String) {
        Invalid("<Invalid>"), EOF("<EOF>"), Bang("!"), Dollar("$"), Amp("&"), ParenL("("), ParenR(")"), Spread("..."),
        Colon(":"), Equals("="), At("@"), BracketL("["), BracketR("]"), BraceL("{"), BraceR("}"), Pipe("|"),
        Name("Name"), Int("Int"), Float("Float"), Str("String"), Block("BlockString");
        override fun toString() = s
    }

    class Tok(val kind: K, val value: String, val line: Int, val col: Int) {
        override fun toString() = if (value.isNotEmpty() || kind == K.Str || kind == K.Block) "$kind ${GoFmt.goQuote(value)}" else kind.toString()
    }

    private class Lexer(src: String) {
        private val s = src.cps()
        private var i = 0
        private var line = 1
        private var lineStart = 0

        private fun col() = i - lineStart + 1
        private fun newline() { line++; lineStart = i }

        fun next(): Tok {
            // Skip the ignored tokens.
            while (i < s.size) {
                val c = s[i]
                when (c) {
                    ' '.code, '\t'.code, ','.code, 0xFEFF -> i++
                    '\n'.code -> { i++; newline() }
                    '\r'.code -> { i++; if (i < s.size && s[i] == '\n'.code) i++; newline() }
                    '#'.code -> while (i < s.size && s[i] != '\n'.code && s[i] != '\r'.code) i++
                    else -> break
                }
            }
            val l = line; val c0 = col()
            if (i >= s.size) return Tok(K.EOF, "", l, c0)
            val c = s[i]
            fun punct(k: K, n: Int = 1): Tok { i += n; return Tok(k, "", l, c0) }
            return when (c) {
                '!'.code -> punct(K.Bang); '$'.code -> punct(K.Dollar); '&'.code -> punct(K.Amp)
                '('.code -> punct(K.ParenL); ')'.code -> punct(K.ParenR); ':'.code -> punct(K.Colon)
                '='.code -> punct(K.Equals); '@'.code -> punct(K.At); '['.code -> punct(K.BracketL)
                ']'.code -> punct(K.BracketR); '{'.code -> punct(K.BraceL); '}'.code -> punct(K.BraceR)
                '|'.code -> punct(K.Pipe)
                '.'.code -> if (i + 2 < s.size && s[i + 1] == '.'.code && s[i + 2] == '.'.code) punct(K.Spread, 3) else Tok(K.Invalid, "", l, c0)
                '"'.code -> if (i + 2 < s.size && s[i + 1] == '"'.code && s[i + 2] == '"'.code) blockString(l, c0) else string(l, c0)
                else -> when {
                    c == '_'.code || c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code -> {
                        val st = i
                        while (i < s.size && (s[i] == '_'.code || s[i] in 'a'.code..'z'.code || s[i] in 'A'.code..'Z'.code || s[i] in '0'.code..'9'.code)) i++
                        Tok(K.Name, s.str(st, i), l, c0)
                    }
                    c == '-'.code || c in '0'.code..'9'.code -> number(l, c0)
                    else -> Tok(K.Invalid, "", l, c0)
                }
            }
        }

        private fun digits(): Boolean { val st = i; while (i < s.size && s[i] in '0'.code..'9'.code) i++; return i > st }

        private fun number(l: Int, c0: Int): Tok {
            val st = i
            var float = false
            if (s[i] == '-'.code) i++
            if (i < s.size && s[i] == '0'.code) { i++; if (i < s.size && s[i] in '0'.code..'9'.code) return Tok(K.Invalid, "", line, col()) }
            else if (!digits()) return Tok(K.Invalid, "", line, col())
            if (i < s.size && s[i] == '.'.code) { float = true; i++; if (!digits()) return Tok(K.Invalid, "", line, col()) }
            if (i < s.size && (s[i] == 'e'.code || s[i] == 'E'.code)) {
                float = true; i++
                if (i < s.size && (s[i] == '+'.code || s[i] == '-'.code)) i++
                if (!digits()) return Tok(K.Invalid, "", line, col())
            }
            if (i < s.size && (s[i] == '.'.code || s[i] == '_'.code || s[i] in 'a'.code..'z'.code || s[i] in 'A'.code..'Z'.code)) return Tok(K.Invalid, "", line, col())
            return Tok(if (float) K.Float else K.Int, s.str(st, i), l, c0)
        }

        private fun string(l: Int, c0: Int): Tok {
            i++
            val sb = StringBuilder()
            while (i < s.size) {
                val c = s[i]
                // gqlparser puts the position of a string token at its content, after the opening quote.
                if (c == '"'.code) { i++; return Tok(K.Str, sb.toString(), l, c0 + 1) }
                if (c == '\n'.code || c == '\r'.code) break
                if (c == '\\'.code) {
                    i++
                    if (i >= s.size) break
                    when (s[i]) {
                        '"'.code -> sb.append('"'); '\\'.code -> sb.append('\\'); '/'.code -> sb.append('/')
                        'b'.code -> sb.append('\b'); 'f'.code -> sb.append('\u000c'); 'n'.code -> sb.append('\n')
                        'r'.code -> sb.append('\r'); 't'.code -> sb.append('\t')
                        'u'.code -> {
                            if (i + 4 >= s.size) return Tok(K.Invalid, "", line, col())
                            val hex = s.str(i + 1, i + 5)
                            val v = hex.toIntOrNull(16) ?: return Tok(K.Invalid, "", line, col())
                            sb.append(v.toChar()); i += 4
                        }
                        else -> return Tok(K.Invalid, "", line, col())
                    }
                    i++
                    continue
                }
                sb.appendCodePoint(c); i++
            }
            return Tok(K.Invalid, "", line, col())
        }

        private fun blockString(l: Int, c0: Int): Tok {
            i += 3
            val sb = StringBuilder()
            while (i < s.size) {
                if (i + 2 < s.size && s[i] == '"'.code && s[i + 1] == '"'.code && s[i + 2] == '"'.code) {
                    i += 3
                    return Tok(K.Block, blockValue(sb.toString()), l, c0 + 3)
                }
                if (i + 3 < s.size && s[i] == '\\'.code && s[i + 1] == '"'.code && s[i + 2] == '"'.code && s[i + 3] == '"'.code) {
                    sb.append("\"\"\""); i += 4; continue
                }
                val c = s[i]
                sb.appendCodePoint(c); i++
                if (c == '\n'.code) newline()
                else if (c == '\r'.code) { if (i < s.size && s[i] == '\n'.code) { sb.append('\n'); i++ }; newline() }
            }
            return Tok(K.Invalid, "", line, col())
        }

        private fun blockValue(raw: String): String {
            val lines = raw.split(Regex("\r\n|\n|\r")).toMutableList()
            var common: Int? = null
            for (ln in lines.drop(1)) {
                val indent = ln.takeWhile { it == ' ' || it == '\t' }.length
                if (indent < ln.length && (common == null || indent < common)) common = indent
            }
            if (common != null) for (k in 1 until lines.size) lines[k] = if (lines[k].length >= common) lines[k].substring(common) else ""
            while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
            return lines.joinToString("\n")
        }
    }

    // ================================================================== AST

    class GType(val named: String, val elem: GType?, val nonNull: Boolean, val line: Int = 0, val col: Int = 0) {
        override fun toString(): String = (if (elem != null) "[$elem]" else named) + (if (nonNull) "!" else "")
        val name: String get() = elem?.name ?: named
    }
    class Child(val name: String, val value: GValue)
    class GValue(val raw: String, val children: List<Child>, val kind: Int, val line: Int = 0, val col: Int = 0)
    class Arg(val name: String, val value: GValue, val line: Int = 0, val col: Int = 0)
    class Dir(val name: String, val args: List<Arg>, val line: Int = 0, val col: Int = 0)
    class VarDef(val desc: String, val variable: String, val type: GType, val default: GValue?, val dirs: List<Dir>, val line: Int = 0, val col: Int = 0)
    sealed class Sel(val line: Int, val col: Int)
    class Field(val alias: String, val name: String, val args: List<Arg>, val dirs: List<Dir>, val sel: List<Sel>, line: Int = 0, col: Int = 0) : Sel(line, col)
    class Spread(val name: String, val dirs: List<Dir>, line: Int = 0, col: Int = 0) : Sel(line, col)
    class Inline(val typeCond: String, val dirs: List<Dir>, val sel: List<Sel>, line: Int = 0, col: Int = 0) : Sel(line, col)
    class Op(val desc: String, val operation: String, val name: String, val vars: List<VarDef>, val dirs: List<Dir>, val sel: List<Sel>, val line: Int = 0, val col: Int = 0)
    class FragDef(val desc: String, val name: String, val vars: List<VarDef>, val typeCond: String, val dirs: List<Dir>, val sel: List<Sel>, val line: Int = 0, val col: Int = 0)
    class QDoc(val ops: List<Op>, val frags: List<FragDef>)

    class FieldDef(val desc: String, val name: String, val args: List<FieldDef>, val default: GValue?, val type: GType, val dirs: List<Dir>, val line: Int = 0, val col: Int = 0)
    class EnumVal(val desc: String, val name: String, val dirs: List<Dir>)
    class Def(val kind: String, val desc: String, val name: String, val dirs: List<Dir>, val interfaces: List<String>, val fields: List<FieldDef>,
              val types: List<String>, val enumValues: List<EnumVal>, val builtIn: Boolean = false, val line: Int = 0, val col: Int = 0)
    class OpType(val operation: String, val type: String)
    class SchemaDef(val desc: String, val dirs: List<Dir>, val opTypes: List<OpType>)
    class DirDef(val desc: String, val name: String, val args: List<FieldDef>, val locations: List<String>, val repeatable: Boolean)
    class SDoc(val schema: List<SchemaDef>, val schemaExt: List<SchemaDef>, val dirs: List<DirDef>, val defs: List<Def>, val exts: List<Def>)

    // Value kinds
    const val VARIABLE = 0; const val INT = 1; const val FLOAT = 2; const val STRING = 3; const val BLOCK = 4
    const val BOOLEAN = 5; const val NULL = 6; const val ENUM = 7; const val LIST = 8; const val OBJECT = 9

    // ================================================================== parser

    private val locations = setOf(
        "QUERY", "MUTATION", "SUBSCRIPTION", "FIELD", "FRAGMENT_DEFINITION", "FRAGMENT_SPREAD", "INLINE_FRAGMENT",
        "VARIABLE_DEFINITION", "SCHEMA", "SCALAR", "OBJECT", "FIELD_DEFINITION", "ARGUMENT_DEFINITION", "INTERFACE",
        "UNION", "ENUM", "ENUM_VALUE", "INPUT_OBJECT", "INPUT_FIELD_DEFINITION",
    )

    private class Parser(src: String) {
        private val lexer = Lexer(src)
        private var peeked: Tok? = null

        fun peek(): Tok = peeked ?: lexer.next().also { peeked = it }
        fun next(): Tok = peek().also { peeked = null }

        fun error(t: Tok, msg: String): Nothing = throw GqlError(msg, t.line, t.col)
        fun unexpected(t: Tok): Nothing = error(t, "Unexpected $t")

        fun skip(k: K): Boolean { if (peek().kind == k) { next(); return true }; return false }
        fun expect(k: K): Tok { val t = peek(); if (t.kind != k) error(t, "Expected $k, found ${t.kind}"); return next() }
        fun expectKeyword(v: String): Tok {
            val t = peek()
            if (t.kind != K.Name || t.value != v) error(t, "Expected \"$v\", found $t")
            return next()
        }
        fun name(): String = expect(K.Name).value

        /** Parses at least one item between [start] and [end], if [start] is present. */
        fun <T> some(start: K, end: K, f: () -> T): List<T> {
            if (!skip(start)) return emptyList()
            val out = ArrayList<T>()
            while (peek().kind != end) {
                if (peek().kind == K.EOF && out.isNotEmpty()) error(peek(), "Expected $end, found ${K.EOF}")
                out += f()
            }
            if (out.isEmpty()) error(peek(), "expected at least one definition, found ${peek().kind}")
            next()
            return out
        }

        fun <T> many(start: K, end: K, f: () -> T): List<T> {
            if (!skip(start)) return emptyList()
            val out = ArrayList<T>()
            while (peek().kind != end) out += f()
            next()
            return out
        }

        fun description(): String = if (peek().kind == K.Str || peek().kind == K.Block) next().value else ""

        // ------------------------------------------------------------ query documents

        fun queryDocument(): QDoc {
            val ops = ArrayList<Op>(); val frags = ArrayList<FragDef>()
            while (peek().kind != K.EOF) {
                val t = peek()
                val desc = description()
                val t2 = peek()
                when {
                    t2.kind == K.BraceL -> ops += Op(desc, "query", "", emptyList(), emptyList(), requiredSelectionSet(), t2.line, t2.col)
                    t2.kind == K.Name -> when (t2.value) {
                        "query", "mutation", "subscription" -> ops += operation(desc)
                        "fragment" -> frags += fragmentDefinition(desc)
                        else -> unexpected(t2)
                    }
                    else -> unexpected(if (desc.isNotEmpty()) t else t2)
                }
            }
            return QDoc(ops, frags)
        }

        private fun operation(desc: String): Op {
            val t = peek()
            val opType = operationType()
            val name = if (peek().kind == K.Name) next().value else ""
            val vars = variableDefinitions()
            val dirs = directives(false)
            return Op(desc, opType, name, vars, dirs, requiredSelectionSet(), t.line, t.col)
        }

        fun operationType(): String {
            val t = expect(K.Name)
            return when (t.value) { "query", "mutation", "subscription" -> t.value; else -> unexpected(t) }
        }

        private fun variableDefinitions(): List<VarDef> = some(K.ParenL, K.ParenR) {
            val t = peek()
            val desc = description()
            expect(K.Dollar)
            val v = name()
            expect(K.Colon)
            val type = typeReference()
            val default = if (skip(K.Equals)) valueLiteral(true) else null
            VarDef(desc, v, type, default, directives(true), t.line, t.col)
        }

        fun requiredSelectionSet(): List<Sel> {
            if (peek().kind != K.BraceL) error(peek(), "Expected ${K.BraceL}, found ${peek().kind}")
            return some(K.BraceL, K.BraceR) { selection() }
        }

        private fun optionalSelectionSet(): List<Sel> = some(K.BraceL, K.BraceR) { selection() }

        private fun selection(): Sel = if (peek().kind == K.Spread) fragment() else field()

        private fun field(): Field {
            val t = peek()
            val alias = name()
            val nm = if (skip(K.Colon)) name() else alias
            val args = arguments(false)
            val dirs = directives(false)
            val sel = if (peek().kind == K.BraceL) optionalSelectionSet() else emptyList()
            return Field(alias, nm, args, dirs, sel, t.line, t.col)
        }

        private fun arguments(isConst: Boolean): List<Arg> = many(K.ParenL, K.ParenR) {
            val t = peek()
            val n = name()
            expect(K.Colon)
            Arg(n, valueLiteral(isConst), t.line, t.col)
        }

        private fun fragment(): Sel {
            val t = expect(K.Spread)
            if (peek().kind == K.Name && peek().value != "on") return Spread(fragmentName(), directives(false), t.line, t.col)
            var cond = ""
            if (peek().value == "on") { next(); cond = name() }
            val dirs = directives(false)
            return Inline(cond, dirs, requiredSelectionSet(), t.line, t.col)
        }

        private fun fragmentDefinition(desc: String): FragDef {
            val t = expectKeyword("fragment")
            val n = fragmentName()
            val vars = variableDefinitions()
            expectKeyword("on")
            val cond = name()
            val dirs = directives(false)
            return FragDef(desc, n, vars, cond, dirs, requiredSelectionSet(), t.line, t.col)
        }

        private fun fragmentName(): String {
            if (peek().value == "on") unexpected(next())
            return name()
        }

        fun valueLiteral(isConst: Boolean): GValue {
            val t = peek()
            return when (t.kind) {
                K.BracketL -> { val ch = many(K.BracketL, K.BracketR) { Child("", valueLiteral(isConst)) }; GValue("", ch, LIST, t.line, t.col) }
                K.BraceL -> {
                    val ch = many(K.BraceL, K.BraceR) { val n = name(); expect(K.Colon); Child(n, valueLiteral(isConst)) }
                    GValue("", ch, OBJECT, t.line, t.col)
                }
                K.Dollar -> { if (isConst) unexpected(t); next(); GValue(name(), emptyList(), VARIABLE, t.line, t.col) }
                K.Int -> { next(); GValue(t.value, emptyList(), INT, t.line, t.col) }
                K.Float -> { next(); GValue(t.value, emptyList(), FLOAT, t.line, t.col) }
                K.Str -> { next(); GValue(t.value, emptyList(), STRING, t.line, t.col) }
                K.Block -> { next(); GValue(t.value, emptyList(), BLOCK, t.line, t.col) }
                K.Name -> {
                    next()
                    GValue(t.value, emptyList(), when (t.value) { "true", "false" -> BOOLEAN; "null" -> NULL; else -> ENUM }, t.line, t.col)
                }
                else -> unexpected(t)
            }
        }

        fun typeReference(): GType {
            val t = peek()
            val base = if (skip(K.BracketL)) { val e = typeReference(); expect(K.BracketR); GType("", e, false, t.line, t.col) }
            else GType(name(), null, false, t.line, t.col)
            return if (skip(K.Bang)) GType(base.named, base.elem, true, t.line, t.col) else base
        }

        fun directives(isConst: Boolean): List<Dir> {
            val out = ArrayList<Dir>()
            while (peek().kind == K.At) {
                val t = next()
                out += Dir(name(), arguments(isConst), t.line, t.col)
            }
            return out
        }

        // ------------------------------------------------------------ schema documents

        fun schemaDocument(): SDoc {
            val schema = ArrayList<SchemaDef>(); val schemaExt = ArrayList<SchemaDef>(); val dirs = ArrayList<DirDef>()
            val defs = ArrayList<Def>(); val exts = ArrayList<Def>()
            while (peek().kind != K.EOF) {
                val descTok = peek()
                val desc = description()
                val t = peek()
                if (t.kind != K.Name) unexpected(t)
                when (t.value) {
                    "scalar", "type", "interface", "union", "enum", "input" -> defs += typeDefinition(desc, false)
                    "schema" -> schema += schemaDefinition(desc)
                    "directive" -> dirs += directiveDefinition(desc)
                    "extend" -> {
                        if (desc.isNotEmpty() || descTok.kind == K.Str || descTok.kind == K.Block) unexpected(descTok)
                        expectKeyword("extend")
                        val p = peek()
                        when (p.value) {
                            "schema" -> schemaExt += schemaExtension()
                            "scalar", "type", "interface", "union", "enum", "input" -> exts += typeDefinition("", true)
                            else -> unexpected(p)
                        }
                    }
                    else -> unexpected(next())
                }
            }
            return SDoc(schema, schemaExt, dirs, defs, exts)
        }

        private fun schemaDefinition(desc: String): SchemaDef {
            expectKeyword("schema")
            val dirs = directives(true)
            return SchemaDef(desc, dirs, some(K.BraceL, K.BraceR) { opTypeDef() })
        }

        private fun opTypeDef(): OpType { val op = operationType(); expect(K.Colon); return OpType(op, name()) }

        private fun schemaExtension(): SchemaDef {
            expectKeyword("schema")
            val dirs = directives(true)
            val ops = some(K.BraceL, K.BraceR) { opTypeDef() }
            if (dirs.isEmpty() && ops.isEmpty()) unexpected(peek())
            return SchemaDef("", dirs, ops)
        }

        private fun implementsInterfaces(): List<String> {
            if (peek().value != "implements") return emptyList()
            next()
            skip(K.Amp)
            val out = ArrayList<String>()
            do { out += name() } while (skip(K.Amp))
            return out
        }

        private fun fieldsDefinition(): List<FieldDef> = some(K.BraceL, K.BraceR) {
            val t = peek()
            val desc = description()
            val n = name()
            val args = argumentDefs()
            expect(K.Colon)
            val type = typeReference()
            FieldDef(desc, n, args, null, type, directives(true), t.line, t.col)
        }

        private fun inputValueDef(): FieldDef {
            val t = peek()
            val desc = description()
            val n = name()
            expect(K.Colon)
            val type = typeReference()
            val default = if (skip(K.Equals)) valueLiteral(true) else null
            return FieldDef(desc, n, emptyList(), default, type, directives(true), t.line, t.col)
        }

        private fun argumentDefs(): List<FieldDef> = some(K.ParenL, K.ParenR) { inputValueDef() }

        private fun typeDefinition(desc: String, ext: Boolean): Def {
            val kw = next()
            val n = name()
            fun def(kind: String, dirs: List<Dir> = emptyList(), ifaces: List<String> = emptyList(), fields: List<FieldDef> = emptyList(),
                    types: List<String> = emptyList(), enums: List<EnumVal> = emptyList()) =
                Def(kind, desc, n, dirs, ifaces, fields, types, enums, false, kw.line, kw.col)
            return when (kw.value) {
                "scalar" -> { val d = directives(true); if (ext && d.isEmpty()) unexpected(peek()); def("SCALAR", d) }
                "type", "interface" -> {
                    val ifaces = implementsInterfaces()
                    val d = directives(true)
                    val f = fieldsDefinition()
                    if (ext && ifaces.isEmpty() && d.isEmpty() && f.isEmpty()) unexpected(peek())
                    def(if (kw.value == "type") "OBJECT" else "INTERFACE", d, ifaces, f)
                }
                "union" -> {
                    val d = directives(true)
                    val types = ArrayList<String>()
                    if (skip(K.Equals)) { skip(K.Pipe); do { types += name() } while (skip(K.Pipe)) }
                    if (ext && d.isEmpty() && types.isEmpty()) unexpected(peek())
                    def("UNION", d, types = types)
                }
                "enum" -> {
                    val d = directives(true)
                    val vals = some(K.BraceL, K.BraceR) { val ds = description(); val vn = name(); EnumVal(ds, vn, directives(true)) }
                    if (ext && d.isEmpty() && vals.isEmpty()) unexpected(peek())
                    def("ENUM", d, enums = vals)
                }
                "input" -> {
                    val d = directives(true)
                    val f = some(K.BraceL, K.BraceR) { inputValueDef() }
                    if (ext && d.isEmpty() && f.isEmpty()) unexpected(peek())
                    def("INPUT_OBJECT", d, fields = f)
                }
                else -> unexpected(kw)
            }
        }

        private fun directiveDefinition(desc: String): DirDef {
            expectKeyword("directive")
            expect(K.At)
            val n = name()
            val args = argumentDefs()
            val repeatable = if (peek().value == "repeatable") { next(); true } else false
            expectKeyword("on")
            skip(K.Pipe)
            val locs = ArrayList<String>()
            do {
                val t = expect(K.Name)
                if (t.value !in locations) unexpected(t)
                locs += t.value
            } while (skip(K.Pipe))
            return DirDef(desc, n, args, locs, repeatable)
        }
    }

    fun parseQuery(s: String): QDoc = Parser(s).queryDocument()
    fun parseSchema(s: String): SDoc = Parser(s).schemaDocument()

    // ================================================================== AST <-> Value (OPA's pruned JSON)

    private fun o(vararg kv: Pair<String, Value?>): Obj = Obj(kv.mapNotNull { (k, v) ->
        when {
            v == null || v is Null -> null
            v is Arr && v.size == 0 -> null
            v is Obj && v.isEmpty() -> null
            else -> Str(k) to v
        }
    })
    private fun s(x: String) = Str(x)
    private fun b(x: Boolean) = Bool(x)
    private fun <T> arr(xs: List<T>, f: (T) -> Value): Value? = if (xs.isEmpty()) null else Arr(xs.map(f))

    fun toValue(t: GType): Value = o("NamedType" to s(t.named), "Elem" to t.elem?.let { toValue(it) }, "NonNull" to b(t.nonNull))
    fun toValue(v: GValue): Value = o("Raw" to s(v.raw), "Children" to arr(v.children) { c -> o("Name" to s(c.name), "Value" to toValue(c.value)) },
        "Kind" to Num(v.kind), "ExpectedTypeHasDefault" to Bool.FALSE)
    private fun args(a: List<Arg>) = arr(a) { o("Name" to s(it.name), "Value" to toValue(it.value)) }
    private fun dirs(d: List<Dir>) = arr(d) { o("Name" to s(it.name), "Arguments" to args(it.args), "Location" to s("")) }
    private fun vars(v: List<VarDef>) = arr(v) {
        o("Description" to s(it.desc), "Variable" to s(it.variable), "Type" to toValue(it.type), "DefaultValue" to it.default?.let { d -> toValue(d) },
            "Directives" to dirs(it.dirs), "Used" to Bool.FALSE)
    }
    private fun sels(sel: List<Sel>): Value? = arr(sel) { x ->
        when (x) {
            is Field -> o("Alias" to s(x.alias), "Name" to s(x.name), "Arguments" to args(x.args), "Directives" to dirs(x.dirs), "SelectionSet" to sels(x.sel))
            is Spread -> o("Name" to s(x.name), "Directives" to dirs(x.dirs))
            is Inline -> o("TypeCondition" to s(x.typeCond), "Directives" to dirs(x.dirs), "SelectionSet" to sels(x.sel))
        }
    }

    fun toValue(d: QDoc): Value = o(
        "Operations" to arr(d.ops) { op ->
            o("Description" to s(op.desc), "Operation" to s(op.operation), "Name" to s(op.name), "VariableDefinitions" to vars(op.vars),
                "Directives" to dirs(op.dirs), "SelectionSet" to sels(op.sel))
        },
        "Fragments" to arr(d.frags) { f ->
            o("Description" to s(f.desc), "Name" to s(f.name), "VariableDefinition" to vars(f.vars), "TypeCondition" to s(f.typeCond),
                "Directives" to dirs(f.dirs), "SelectionSet" to sels(f.sel))
        },
    )

    private fun fieldDefs(f: List<FieldDef>): Value? = arr(f) {
        o("Description" to s(it.desc), "Name" to s(it.name), "Arguments" to fieldDefs(it.args), "DefaultValue" to it.default?.let { d -> toValue(d) },
            "Type" to toValue(it.type), "Directives" to dirs(it.dirs))
    }
    private fun def(d: Def): Value = o("Kind" to s(d.kind), "Description" to s(d.desc), "Name" to s(d.name), "Directives" to dirs(d.dirs),
        "Interfaces" to arr(d.interfaces) { s(it) }, "Fields" to fieldDefs(d.fields), "Types" to arr(d.types) { s(it) },
        "EnumValues" to arr(d.enumValues) { o("Description" to s(it.desc), "Name" to s(it.name), "Directives" to dirs(it.dirs)) },
        "BuiltIn" to b(d.builtIn))
    private fun schemaDefs(x: List<SchemaDef>) = arr(x) {
        o("Description" to s(it.desc), "Directives" to dirs(it.dirs), "OperationTypes" to arr(it.opTypes) { t -> o("Operation" to s(t.operation), "Type" to s(t.type)) })
    }

    fun toValue(d: SDoc): Value = o(
        "Schema" to schemaDefs(d.schema), "SchemaExtension" to schemaDefs(d.schemaExt),
        "Directives" to arr(d.dirs) { o("Description" to s(it.description()), "Name" to s(it.name), "Arguments" to fieldDefs(it.args),
            "Locations" to arr(it.locations) { l -> s(l) }, "IsRepeatable" to b(it.repeatable)) },
        "Definitions" to arr(d.defs) { def(it) }, "Extensions" to arr(d.exts) { def(it) },
    )

    private fun DirDef.description() = desc

    // --- Value -> AST, for AST objects that come back in as arguments

    private fun Value?.str(k: String) = ((this as? Obj)?.get(k) as? Str)?.value ?: ""
    private fun Value?.bool(k: String) = ((this as? Obj)?.get(k) as? Bool)?.value ?: false
    private fun Value?.list(k: String): List<Value> = ((this as? Obj)?.get(k) as? Arr)?.items ?: emptyList()
    private fun Value?.get(k: String): Value? = (this as? Obj)?.get(k)

    private fun gtype(v: Value?): GType = GType(v.str("NamedType"), v.get("Elem")?.let { gtype(it) }, v.bool("NonNull"))
    private fun gvalue(v: Value?): GValue = GValue(v.str("Raw"), v.list("Children").map { Child(it.str("Name"), gvalue(it.get("Value"))) },
        (v.get("Kind") as? Num)?.toIntOrNull() ?: 0)
    private fun gargs(v: List<Value>) = v.map { Arg(it.str("Name"), gvalue(it.get("Value"))) }
    private fun gdirs(v: List<Value>) = v.map { Dir(it.str("Name"), gargs(it.list("Arguments"))) }
    private fun gvars(v: List<Value>) = v.map { VarDef(it.str("Description"), it.str("Variable"), gtype(it.get("Type")), it.get("DefaultValue")?.let { d -> gvalue(d) }, gdirs(it.list("Directives"))) }
    private fun gsels(v: List<Value>): List<Sel> = v.map {
        when {
            it.get("Alias") != null || it.get("Arguments") != null || (it.get("Name") != null && it.get("SelectionSet") != null) ->
                Field(it.str("Alias").ifEmpty { it.str("Name") }, it.str("Name"), gargs(it.list("Arguments")), gdirs(it.list("Directives")), gsels(it.list("SelectionSet")))
            it.get("SelectionSet") != null || it.get("TypeCondition") != null -> Inline(it.str("TypeCondition"), gdirs(it.list("Directives")), gsels(it.list("SelectionSet")))
            else -> Spread(it.str("Name"), gdirs(it.list("Directives")))
        }
    }
    fun qdoc(v: Value): QDoc = QDoc(
        v.list("Operations").map { Op(it.str("Description"), it.str("Operation").ifEmpty { "query" }, it.str("Name"), gvars(it.list("VariableDefinitions")), gdirs(it.list("Directives")), gsels(it.list("SelectionSet"))) },
        v.list("Fragments").map { FragDef(it.str("Description"), it.str("Name"), gvars(it.list("VariableDefinition")), it.str("TypeCondition"), gdirs(it.list("Directives")), gsels(it.list("SelectionSet"))) },
    )
    private fun gfields(v: List<Value>): List<FieldDef> = v.map { FieldDef(it.str("Description"), it.str("Name"), gfields(it.list("Arguments")), it.get("DefaultValue")?.let { d -> gvalue(d) }, gtype(it.get("Type")), gdirs(it.list("Directives"))) }
    private fun gdef(it: Value) = Def(it.str("Kind"), it.str("Description"), it.str("Name"), gdirs(it.list("Directives")), it.list("Interfaces").map { x -> (x as Str).value },
        gfields(it.list("Fields")), it.list("Types").map { x -> (x as Str).value }, it.list("EnumValues").map { e -> EnumVal(e.str("Description"), e.str("Name"), gdirs(e.list("Directives"))) }, it.bool("BuiltIn"))
    private fun gschema(v: List<Value>) = v.map { SchemaDef(it.str("Description"), gdirs(it.list("Directives")), it.list("OperationTypes").map { t -> OpType(t.str("Operation"), t.str("Type")) }) }
    fun sdoc(v: Value): SDoc = SDoc(gschema(v.list("Schema")), gschema(v.list("SchemaExtension")),
        v.list("Directives").map { DirDef(it.str("Description"), it.str("Name"), gfields(it.list("Arguments")), it.list("Locations").map { l -> (l as Str).value }, it.bool("IsRepeatable")) },
        v.list("Definitions").map { gdef(it) }, v.list("Extensions").map { gdef(it) })

    // ================================================================== load and validate schemas

    class Schema(val types: Map<String, Def>, val directives: Map<String, DirDef>, val query: String?, val mutation: String?, val subscription: String?)

    private val prelude: SDoc by lazy {
        parseSchema("""
            scalar Int
            scalar Float
            scalar String
            scalar Boolean
            scalar ID
            directive @include(if: Boolean!) on FIELD | FRAGMENT_SPREAD | INLINE_FRAGMENT
            directive @skip(if: Boolean!) on FIELD | FRAGMENT_SPREAD | INLINE_FRAGMENT
            directive @deprecated(reason: String = "No longer supported") on FIELD_DEFINITION | ARGUMENT_DEFINITION | INPUT_FIELD_DEFINITION | ENUM_VALUE
            directive @specifiedBy(url: String!) on SCALAR
            directive @oneOf on INPUT_OBJECT
            directive @defer(if: Boolean = true, label: String) on FRAGMENT_SPREAD | INLINE_FRAGMENT
        """.trimIndent())
    }

    private fun schemaError(msg: String, line: Int = 0, col: Int = 0): Nothing = throw GqlError(msg, line, col)

    private val inputKinds = setOf("SCALAR", "ENUM", "INPUT_OBJECT")
    private val outputKinds = setOf("SCALAR", "OBJECT", "INTERFACE", "UNION", "ENUM")

    /** The gqlparser `LoadSchema` and `ValidateSchemaDocument`. This has the rules that the conformance suite tests. */
    fun loadSchema(doc: SDoc): Schema {
        val types = LinkedHashMap<String, Def>()
        val dirs = LinkedHashMap<String, DirDef>()
        for (d in prelude.defs) types[d.name] = Def(d.kind, d.desc, d.name, d.dirs, d.interfaces, d.fields, d.types, d.enumValues, true)
        for (d in prelude.dirs) dirs[d.name] = d
        for (d in doc.defs) {
            if (types[d.name]?.builtIn == false) schemaError("Cannot redeclare type ${d.name}.", d.line, d.col)
            types[d.name] = d
        }
        for (d in doc.dirs) {
            if (d.name in dirs && prelude.dirs.none { it.name == d.name }) schemaError("Cannot redeclare directive ${d.name}.")
            dirs[d.name] = d
        }
        for (e in doc.exts) {
            val cur = types[e.name]
            types[e.name] = if (cur == null) e else {
                if (cur.kind != e.kind) schemaError("Cannot extend type ${e.name} because the base type is a ${cur.kind}, not ${e.kind}.", e.line, e.col)
                Def(cur.kind, cur.desc, cur.name, cur.dirs + e.dirs, cur.interfaces + e.interfaces, cur.fields + e.fields, cur.types + e.types, cur.enumValues + e.enumValues, cur.builtIn, cur.line, cur.col)
            }
        }
        var query: String? = null; var mutation: String? = null; var subscription: String? = null
        val schemaDefs = doc.schema + doc.schemaExt
        if (doc.schema.size > 1) schemaError("Cannot have multiple schema entry points, consider schema extensions instead.")
        for (sd in schemaDefs) for (ot in sd.opTypes) {
            val t = types[ot.type] ?: schemaError("Schema root ${ot.operation} refers to a type ${ot.type} that does not exist.")
            if (t.kind != "OBJECT") schemaError("Schema root ${ot.operation} refers to a type ${ot.type} that is not an object.")
            when (ot.operation) { "query" -> query = ot.type; "mutation" -> mutation = ot.type; "subscription" -> subscription = ot.type }
        }
        if (schemaDefs.isEmpty()) {
            if (types["Query"]?.kind == "OBJECT") query = "Query"
            if (types["Mutation"]?.kind == "OBJECT") mutation = "Mutation"
            if (types["Subscription"]?.kind == "OBJECT") subscription = "Subscription"
        }

        fun checkType(t: GType, allowed: Set<String>, what: String, line: Int, col: Int) {
            val d = types[t.name] ?: schemaError("Undefined type ${t.name}.", line, col)
            if (d.kind !in allowed) schemaError("$what must be ${if (allowed === inputKinds) "an input" else "an output"} type, not ${d.kind}.", line, col)
        }
        for (d in types.values) {
            if (d.builtIn) continue
            if (d.name.startsWith("__")) schemaError("Name \"${d.name}\" must not begin with \"__\", which is reserved by GraphQL introspection.", d.line, d.col)
            when (d.kind) {
                "OBJECT", "INTERFACE" -> {
                    if (d.fields.isEmpty()) schemaError("${d.kind} ${d.name}: must define one or more fields.", d.line, d.col)
                    val seen = HashSet<String>()
                    for (f in d.fields) {
                        if (!seen.add(f.name)) schemaError("Field ${d.name}.${f.name} can only be defined once.", f.line, f.col)
                        checkType(f.type, outputKinds, "${d.name}.${f.name}", f.line, f.col)
                        for (a in f.args) checkType(a.type, inputKinds, "${d.name}.${f.name}(${a.name})", a.line, a.col)
                    }
                    for (iname in d.interfaces) {
                        val iface = types[iname] ?: schemaError("Undefined type \"$iname\".", d.line, d.col)
                        if (iface.kind != "INTERFACE") schemaError("${d.kind} ${d.name} must only implement interfaces, not ${iface.kind} $iname.", d.line, d.col)
                        for (f in iface.fields) {
                            val impl = d.fields.firstOrNull { it.name == f.name } ?: schemaError("For ${d.name} to implement $iname it must have a field called ${f.name}.", d.line, d.col)
                            if (!isSubType(types, impl.type, f.type)) schemaError("For ${d.name} to implement $iname the field ${f.name} must have type ${f.type}.", d.line, d.col)
                        }
                        for (transitive in iface.interfaces) if (transitive !in d.interfaces)
                            schemaError("${d.kind} ${d.name} must implement $transitive because it is implemented by $iname.", d.line, d.col)
                    }
                }
                "INPUT_OBJECT" -> {
                    if (d.fields.isEmpty()) schemaError("INPUT_OBJECT ${d.name}: must define one or more input fields.", d.line, d.col)
                    for (f in d.fields) checkType(f.type, inputKinds, "${d.name}.${f.name}", f.line, f.col)
                }
                "UNION" -> {
                    if (d.types.isEmpty()) schemaError("UNION ${d.name}: must define one or more unique member types.", d.line, d.col)
                    for (m in d.types) {
                        val t = types[m] ?: schemaError("Undefined type \"$m\".", d.line, d.col)
                        if (t.kind != "OBJECT") schemaError("UNION type \"$m\" must be OBJECT.", d.line, d.col)
                    }
                }
                "ENUM" -> {
                    if (d.enumValues.isEmpty()) schemaError("ENUM ${d.name}: must define one or more unique enum values.", d.line, d.col)
                    val seen = HashSet<String>()
                    for (v in d.enumValues) if (!seen.add(v.name)) schemaError("Enum value ${d.name}.${v.name} can only be defined once.", d.line, d.col)
                }
            }
        }
        for (d in doc.dirs) for (a in d.args) checkType(a.type, inputKinds, "@${d.name}(${a.name})", a.line, a.col)
        return Schema(types, dirs, query, mutation, subscription)
    }

    private fun isSubType(types: Map<String, Def>, sub: GType, sup: GType): Boolean {
        if (sup.nonNull && !sub.nonNull) return false
        if (sub.nonNull && !sup.nonNull) return isSubType(types, GType(sub.named, sub.elem, false), sup)
        if ((sub.elem != null) != (sup.elem != null)) return false
        if (sub.elem != null) return isSubType(types, sub.elem, sup.elem!!)
        if (sub.named == sup.named) return true
        val supDef = types[sup.named] ?: return false
        val subDef = types[sub.named] ?: return false
        return (supDef.kind == "INTERFACE" && sup.named in subDef.interfaces) || (supDef.kind == "UNION" && sub.named in supDef.types)
    }

    // ================================================================== validate queries

    private class Validator(val schema: Schema, val doc: QDoc) {
        /**
         * A validation error. gqlparser ends the text of a list of errors with a newline, and OPA then removes ".\n".
         * Thus a message loses its period, and a message without a period keeps the newline.
         */
        fun fail(msg: String, line: Int, col: Int): Nothing = throw GqlError("$msg\n".removeSuffix(".\n"), line, col)
        val frags = HashMap<String, FragDef>()

        fun possibleTypes(d: Def): Set<String> = when (d.kind) {
            "OBJECT" -> setOf(d.name)
            "INTERFACE" -> schema.types.values.filter { d.name in it.interfaces && it.kind == "OBJECT" }.map { it.name }.toSet()
            "UNION" -> d.types.toSet()
            else -> emptySet()
        }

        fun validate() {
            for (f in doc.frags) {
                if (frags.put(f.name, f) != null) fail("There can be only one fragment named \"${f.name}\".", f.line, f.col)
            }
            val anon = doc.ops.count { it.name.isEmpty() }
            if (anon > 0 && doc.ops.size > 1) doc.ops.first { it.name.isEmpty() }.let { fail("This anonymous operation must be the only defined operation.", it.line, it.col) }
            val names = HashSet<String>()
            for (op in doc.ops) if (op.name.isNotEmpty() && !names.add(op.name)) fail("There can be only one operation named \"${op.name}\".", op.line, op.col)
            val usedFrags = HashSet<String>()
            for (op in doc.ops) {
                val rootName = when (op.operation) { "mutation" -> schema.mutation; "subscription" -> schema.subscription; else -> schema.query }
                    ?: fail("Schema does not support operation type \"${op.operation}\"", op.line, op.col)
                val root = schema.types[rootName]!!
                val vars = LinkedHashMap<String, VarDef>()
                for (v in op.vars) {
                    if (vars.put(v.variable, v) != null) fail("There can be only one variable named \"$${v.variable}\".", v.line, v.col)
                    val t = schema.types[v.type.name] ?: fail("Unknown type \"${v.type.name}\".", v.type.line, v.type.col)
                    if (t.kind !in inputKinds) fail("Variable \"$${v.variable}\" cannot be non-input type \"${v.type}\".", v.type.line, v.type.col)
                    v.default?.let { checkValue(it, v.type, vars, mutableSetOf()) }
                }
                val used = LinkedHashSet<String>()
                checkDirectives(op.dirs, op.operation.uppercase(), vars, used, op.line, op.col)
                checkSelections(op.sel, root, vars, used, usedFrags, HashSet())
                for (v in op.vars) if (v.variable !in used) {
                    fail(if (op.name.isEmpty()) "Variable \"$${v.variable}\" is never used." else "Variable \"$${v.variable}\" is never used in operation \"${op.name}\".", v.line, v.col)
                }
            }
            for (f in doc.frags) if (f.name !in usedFrags) fail("Fragment \"${f.name}\" is never used.", f.line, f.col)
        }

        fun checkDirectives(ds: List<Dir>, location: String, vars: Map<String, VarDef>, used: MutableSet<String>, line: Int, col: Int) {
            val seen = HashSet<String>()
            for (d in ds) {
                val def = schema.directives[d.name] ?: fail("Unknown directive \"@${d.name}\".", d.line, d.col)
                if (location !in def.locations) fail("Directive \"@${d.name}\" may not be used on $location.", d.line, d.col)
                if (!def.repeatable && !seen.add(d.name)) fail("The directive \"@${d.name}\" can only be used once at this location.", d.line, d.col)
                checkArgs(d.args, def.args, "directive \"@${d.name}\"", "Directive \"@${d.name}\"", vars, used, d.line, d.col)
            }
        }

        fun checkArgs(args: List<Arg>, defs: List<FieldDef>, onWhat: String, ownerMsg: String, vars: Map<String, VarDef>, used: MutableSet<String>, line: Int, col: Int) {
            val seen = HashSet<String>()
            for (a in args) {
                if (!seen.add(a.name)) fail("There can be only one argument named \"${a.name}\".", a.line, a.col)
                val def = defs.firstOrNull { it.name == a.name } ?: fail("Unknown argument \"${a.name}\" on $onWhat.", a.line, a.col)
                checkValue(a.value, def.type, vars, used, hasDefault = def.default != null)
            }
            for (def in defs) if (def.type.nonNull && def.default == null) {
                val a = args.firstOrNull { it.name == def.name }
                if (a == null || a.value.kind == NULL) fail("$ownerMsg argument \"${def.name}\" of type \"${def.type}\" is required, but it was not provided.", line, col)
            }
        }

        fun checkValue(v: GValue, t: GType, vars: Map<String, VarDef>, used: MutableSet<String>, hasDefault: Boolean = false) {
            if (v.kind == VARIABLE) {
                val vd = vars[v.raw] ?: fail("Variable \"$${v.raw}\" is not defined.", v.line, v.col)
                used += v.raw
                // VariablesInAllowedPosition
                val effective = if (vd.default != null && vd.default.kind != NULL || hasDefault) GType(vd.type.named, vd.type.elem, true) else vd.type
                if (!isSubType(schema.types, effective, t))
                    fail("Variable \"$${v.raw}\" of type \"${vd.type}\" used in position expecting type \"$t\".", v.line, v.col)
                return
            }
            if (v.kind == NULL) {
                if (t.nonNull) fail("Expected value of type \"$t\", found null.", v.line, v.col)
                return
            }
            if (t.elem != null) {
                if (v.kind == LIST) v.children.forEach { checkValue(it.value, t.elem, vars, used) } else checkValue(v, t.elem, vars, used)
                return
            }
            val def = schema.types[t.named] ?: return
            fun bad(): Nothing = fail("${when (v.kind) { STRING, BLOCK -> "String"; INT -> "Int"; FLOAT -> "Float"; BOOLEAN -> "Boolean"; ENUM -> "Enum \"${v.raw}\""; LIST -> "List"; else -> "Object" }} cannot represent a non ${t.named} value: ${v.raw}", v.line, v.col)
            when (def.kind) {
                "ENUM" -> { if (v.kind != ENUM || def.enumValues.none { it.name == v.raw }) fail("Value \"${v.raw}\" does not exist in \"${t.named}\" enum.", v.line, v.col) }
                "INPUT_OBJECT" -> {
                    if (v.kind != OBJECT) bad()
                    val seen = HashSet<String>()
                    for (c in v.children) {
                        if (!seen.add(c.name)) fail("There can be only one input field named \"${c.name}\".", c.value.line, c.value.col)
                        val f = def.fields.firstOrNull { it.name == c.name } ?: fail("Field \"${c.name}\" is not defined by type \"${t.named}\".", c.value.line, c.value.col)
                        checkValue(c.value, f.type, vars, used)
                    }
                    for (f in def.fields) if (f.type.nonNull && f.default == null && v.children.none { it.name == f.name })
                        fail("Field \"${t.named}.${f.name}\" of required type \"${f.type}\" was not provided.", v.line, v.col)
                }
                "SCALAR" -> when (t.named) {
                    "Int" -> if (v.kind != INT) bad()
                    "Float" -> if (v.kind != INT && v.kind != FLOAT) bad()
                    "String" -> if (v.kind != STRING && v.kind != BLOCK) bad()
                    "Boolean" -> if (v.kind != BOOLEAN) bad()
                    "ID" -> if (v.kind != STRING && v.kind != BLOCK && v.kind != INT) bad()
                    else -> {}
                }
            }
        }

        fun checkSelections(sel: List<Sel>, parent: Def, vars: Map<String, VarDef>, used: MutableSet<String>, usedFrags: MutableSet<String>, visiting: MutableSet<String>) {
            for (s in sel) when (s) {
                is Field -> {
                    checkDirectives(s.dirs, "FIELD", vars, used, s.line, s.col)
                    if (s.name == "__typename") {
                        if (s.sel.isNotEmpty()) fail("Field \"__typename\" must not have a selection since type \"String!\" has no subfields.", s.line, s.col)
                        continue
                    }
                    if ((s.name == "__schema" || s.name == "__type") && parent.name == schema.query) continue
                    val fdef = (if (parent.kind == "OBJECT" || parent.kind == "INTERFACE") parent.fields.firstOrNull { it.name == s.name } else null)
                        ?: fail("Cannot query field \"${s.name}\" on type \"${parent.name}\".", s.line, s.col)
                    checkArgs(s.args, fdef.args, "field \"${parent.name}.${s.name}\"", "Field \"${s.name}\"", vars, used, s.line, s.col)
                    val t = schema.types[fdef.type.name] ?: continue
                    if (t.kind == "SCALAR" || t.kind == "ENUM") {
                        if (s.sel.isNotEmpty()) fail("Field \"${s.name}\" must not have a selection since type \"${fdef.type}\" has no subfields.", s.line, s.col)
                    } else {
                        if (s.sel.isEmpty()) fail("Field \"${s.name}\" of type \"${fdef.type}\" must have a selection of subfields. Did you mean \"${s.name} { ... }\"?", s.line, s.col)
                        checkSelections(s.sel, t, vars, used, usedFrags, visiting)
                    }
                }
                is Inline -> {
                    checkDirectives(s.dirs, "INLINE_FRAGMENT", vars, used, s.line, s.col)
                    val t = if (s.typeCond.isEmpty()) parent else typeCondition(s.typeCond, parent, null, s.line, s.col)
                    checkSelections(s.sel, t, vars, used, usedFrags, visiting)
                }
                is Spread -> {
                    checkDirectives(s.dirs, "FRAGMENT_SPREAD", vars, used, s.line, s.col)
                    val f = frags[s.name] ?: fail("Unknown fragment \"${s.name}\".", s.line, s.col)
                    usedFrags += s.name
                    if (s.name in visiting) fail("Cannot spread fragment \"${s.name}\" within itself.", s.line, s.col)
                    val t = typeCondition(f.typeCond, parent, s.name, s.line, s.col)
                    checkDirectives(f.dirs, "FRAGMENT_DEFINITION", vars, used, f.line, f.col)
                    visiting += s.name
                    checkSelections(f.sel, t, vars + f.vars.associateBy { it.variable }, used, usedFrags, visiting)
                    visiting -= s.name
                }
            }
        }

        fun typeCondition(name: String, parent: Def, fragName: String?, line: Int, col: Int): Def {
            val t = schema.types[name] ?: fail("Unknown type \"$name\".", line, col)
            if (t.kind !in setOf("OBJECT", "INTERFACE", "UNION"))
                fail(if (fragName != null) "Fragment \"$fragName\" cannot condition on non composite type \"$name\"." else "Fragment cannot condition on non composite type \"$name\".", line, col)
            if (possibleTypes(t).intersect(possibleTypes(parent)).isEmpty())
                fail(if (fragName != null) "Fragment \"$fragName\" cannot be spread here as objects of type \"${parent.name}\" can never be of type \"$name\"."
                else "Fragment cannot be spread here as objects of type \"${parent.name}\" can never be of type \"$name\".", line, col)
            return t
        }
    }

    fun validateQuery(schema: Schema, doc: QDoc) = Validator(schema, doc).validate()

    // ================================================================== builtins

    private fun queryArg(v: Value): QDoc = when (v) {
        is Str -> parseQuery(v.value)
        is Obj -> qdoc(v)
        else -> throw typeError(1, v, "string", "object")
    }

    private fun schemaArg(v: Value, pos: Int): SDoc = when (v) {
        is Str -> parseSchema(v.value)
        is Obj -> sdoc(v)
        else -> throw typeError(pos, v, "string", "object")
    }

    private inline fun <T> gql(f: () -> T): T = try { f() } catch (e: GqlError) { throw BuiltinException(e.message) }

    val all = listOf(
        Builtin("graphql.parse_query", Type.function(ScalarType.STRING, result = Type.objectOf(Type.ANY, Type.ANY))) { args -> gql { toValue(parseQuery(args.str(0))) } },
        Builtin("graphql.parse_schema", Type.function(ScalarType.STRING, result = Type.objectOf(Type.ANY, Type.ANY))) { args -> gql { toValue(parseSchema(args.str(0))) } },
        Builtin("graphql.schema_is_valid", Type.function(Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), result = ScalarType.BOOLEAN)) { args ->
            Bool(try { loadSchema(schemaArg(args[0], 1)); true } catch (e: GqlError) { false })
        },
        Builtin("graphql.is_valid", Type.function(Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), result = ScalarType.BOOLEAN)) { args ->
            Bool(try {
                val q = queryArg(args[0])
                validateQuery(loadSchema(schemaArg(args[1], 2)), q)
                true
            } catch (e: GqlError) { false })
        },
        Builtin("graphql.parse_and_verify", Type.function(Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), result = ArrayType(listOf(ScalarType.BOOLEAN, Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY)), null))) { args ->
            try {
                val q = queryArg(args[0])
                val sd = schemaArg(args[1], 2)
                validateQuery(loadSchema(sd), q)
                Arr(listOf(Bool.TRUE, toValue(q), toValue(sd)))
            } catch (e: GqlError) { Arr(listOf(Bool.FALSE, Obj.EMPTY, Obj.EMPTY)) }
        },
        Builtin("graphql.parse", Type.function(Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), Type.anyOf(ScalarType.STRING, Type.objectOf(Type.ANY, Type.ANY)), result = ArrayType(listOf(Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY)), null))) { args ->
            gql {
                val q = queryArg(args[0])
                val sd = schemaArg(args[1], 2)
                validateQuery(loadSchema(sd), q)
                Arr(listOf(toValue(q), toValue(sd)))
            }
        },
    )
}
