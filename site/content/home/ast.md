With OPA, a check of your policies against the rules of your team starts from the JSON of `opa parse`. The parser and the compiler of rego4k produce **Kotlin data classes**.

Write the **static analysis** that your team needs, for example to find the rules that read a part of the input. [`rego4k-server-lsp`](/docs/modules/#rego4k-server-lsp), a **language server** for Rego, is built on the same AST.

**Replace it:** `Parser` and `Compiler` are interfaces. Give your own to `Rego` as its `parser` and its `compiler`.
