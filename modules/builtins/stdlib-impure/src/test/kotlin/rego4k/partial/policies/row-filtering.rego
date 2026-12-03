# Row-level filtering: the posts that the user can read, from a partial set.
# query: data.example.allow == true
# unknowns: data.posts
# input: {"method": "GET", "path": ["posts"], "subject": {"user": "bob"}}
package example

allow if {
	input.method == "GET"
	input.path == ["posts"]
	allowed[_]
}

allowed contains post if {
	some post in data.posts
	post.author == input.subject.user
}
