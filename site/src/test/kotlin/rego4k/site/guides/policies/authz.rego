# example guide-policy
package authz

default allow := false

allow if "admin" in input.user.roles

allow if {
	input.method == "GET"
	"viewer" in input.user.roles
}

reasons contains "the user is not an admin" if not "admin" in input.user.roles
# example end
