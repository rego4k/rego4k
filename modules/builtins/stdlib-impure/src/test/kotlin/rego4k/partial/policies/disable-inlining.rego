# The option --disable-inlining: the evaluator writes support rules for the rules at the refs, and does not inline them.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice"}
# options: --disable-inlining data.example.is_owner --disable-inlining data.example.f
package example

allow if is_owner

allow if f(input.document) == "public"

allow if is_reader

is_owner if input.document.owner == input.user

is_reader if input.user in input.document.readers

f(doc) := doc.visibility
