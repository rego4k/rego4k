# query: data.rules.sql = true
# unknowns: data.file
# input: {"user": {"name": "alice"}}
package rules

sql if allowed[_]

allowed contains file if {
	some file
	file = data.file[file]
	file.owner = input.user.name
}
