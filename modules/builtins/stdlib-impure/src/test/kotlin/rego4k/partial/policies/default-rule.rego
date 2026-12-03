# A default rule: the query can see the default value, so the rule is a support rule.
# query: x = data.example.level
# unknowns: input.document
# input: {"user": "alice"}
package example

default level := "none"

level := "owner" if input.document.owner == input.user

level := "reader" if input.user in input.document.readers
