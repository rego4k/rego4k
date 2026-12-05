# query: data.repro.violation == true
# unknowns: input.resources[0].name
# input: {"resources": [{"name": null}, {"name": "b"}]}
package repro

import future.keywords.not

has_a if {
	some r in input.resources
	r.name == "a"
}

violation if not has_a
