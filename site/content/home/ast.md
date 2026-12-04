rego4k, parses Rego source code as **Kotlin data classes** that are easy to work with. Rules, expressions and terms are 
sealed interfaces, so a `when` over them is exhaustive, and the compiler tells you about the case that you forgot.

**Analyse:** find the rules that read a part of the input, the builtins that a bundle calls, or the rules that break
your team's conventions. Run the check as a JUnit test in your build.

**Transform:** rewrite a policy with `copy()` on the parts that you change.

**Generate:** you can turn your own DSLs in to Rego code.

rego4k's tools work on the same AST: [tree shaking](#shaking) removes the rules that a decision cannot reach, 
partial evaluation turns known input into residual queries, and [`rego4k-formatter`](/docs/modules/#rego4k-formatter) 
gives the output of `opa fmt`, byte for byte.

[`rego4k-server-lsp`](/docs/modules/#rego4k-server-lsp), a **language server** for Rego, is built on the same AST.
