# example why-data-filtering
package example

allow if {
	input.method == "GET"
	input.document.owner == input.user
}

allow if {
	input.method == "GET"
	input.document.public == true
}
# example end
