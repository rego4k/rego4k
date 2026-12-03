# rego4k-formatter

`rego4k-formatter` formats Rego v1 modules. Its output is the output of `opa fmt` of OPA 1.23.0, byte for byte. It is a
port of OPA's `v1/format/format.go`.

```kotlin
val text = Formatter.format(source)
```

- A source that does not parse gives the `RegoException` of the parser.
- As `opa fmt` does, the formatter parses its result. If the result does not parse, the formatter throws a
  `FormatException`. For example, OPA's formatter writes `default p.q()` with no value, and that text does not parse.
- The parser reads the `# METADATA` blocks as comments, so the module needs no YAML builtin.

The language server (`rego4k-lsp`) uses the formatter for `textDocument/formatting`.

## Why it is a separate module

The formatter uses only the public API of core: the parser and the AST with its source locations. An application that
only evaluates policies does not need it. A separate module also keeps the port of `format.go` away from the evaluator.

## How it works

OPA's formatter keeps the line breaks of the source. For example, a collection on more lines stays on more lines, and
two one-line rules on adjacent rows stay together. Thus it reads the locations of OPA's AST: the row, the column and
the source text of each node. The formatter of rego4k gives the same locations to the nodes of rego4k's AST
(`Locations.kt`, `Loc`):

- A term in parentheses starts at its `(`, as in OPA.
- The head of a rule ends at its last token. The location of a rule holds its `else` branches.
- OPA's parser gives one location to all the nodes of the head of a rule of a more body (`p if { a } { b }`), and to
  all the nodes of the body of an `else` branch without braces. The formatter does the same (`Layout.overrideLoc`).
- A term that OPA's parser makes without a location, for example the `0` of `-x`, makes the formatter keep the order
  and the line of the elements of its collection.

The writers of the nodes have the names of the functions of `format.go`, for example `writeRule`, `writeExpr` and
`writeIterable`. Each writer takes the comments that the formatter did not write yet, and gives the comments that remain.
A comment at a place where OPA cannot keep it is an `UnexpectedComment`. Then the formatter writes the source text of
the node, as OPA does.

## Tests

- `FormatterTest` examines small modules. Each expected text is the output of `opa fmt`.
- `OpaFormatTest` compares the formatter with `opa fmt` on the 2513 modules of OPA's conformance suite, and on a
  mutation of the layout of each module (`LayoutMutations.kt`). A second format must not change a result. The test needs
  the opa binary in `OPA_BIN` or `.bench-tools/opa`.

The test formats 5026 modules: the 2513 modules of the conformance suite and 2513 mutations. 4946 modules give OPA's
text, byte for byte. These are all the modules that both formatters format. Each of the other 80 modules gives an
error in one of the two, for a reason above. 104 results change in a second format, and each gives the text of OPA's
second format. Of the 74 Rego v1 test files of OPA's formatter, 73 give OPA's text (see Limits).

## Limits

- The formatter formats Rego v1 only. It does not convert Rego v0 to v1.
- It does not do the checks of `opa fmt` for Rego v1 after the parse, for example the check for duplicate imports.
- A comment inside a placeholder of a template string, or inside parentheses, can give a different layout from OPA's.
- If the parser of rego4k does not read a text that OPA's parser reads, the formatter gives a `FormatException` where
  `opa fmt` gives a text. For example, the parser of rego4k does not read `as["foo"] := 1`.
