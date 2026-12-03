# Builtins with an unknown operand: the evaluator saves the calls.
# query: data.example.allow == true
# unknowns: input.document
# input: {"prefix": "public/"}
package example

allow if startswith(input.document.path, input.prefix)

allow if count(input.document.tags) > 2

allow if lower(input.document.owner) == "alice"
