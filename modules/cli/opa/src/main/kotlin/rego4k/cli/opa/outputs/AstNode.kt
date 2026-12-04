package rego4k.cli.opa.outputs

import rego4k.values.Value

/**
 * A [value] of OPA's AST JSON in a [JsonStruct]. Its members have the order of the fields of OPA's nodes, for example
 * `head` before `body` in a rule (see [rego4k.encodings.AstJsonText]).
 */
class AstNode(val value: Value)
