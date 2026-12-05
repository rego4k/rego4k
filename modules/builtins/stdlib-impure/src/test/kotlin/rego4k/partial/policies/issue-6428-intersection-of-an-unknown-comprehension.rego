# query: data.test.allow == true
# unknowns: input.book
# input: {"user": {"tags": ["1", "3", "3"]}, "book": {"tags": ["1", "3"]}}
package test

default allow := false

allow if {
	bt = {tag | tag := input.book.tags[_]}
	ut = {tag | tag := input.user.tags[_]}
	bt & ut == bt
}
