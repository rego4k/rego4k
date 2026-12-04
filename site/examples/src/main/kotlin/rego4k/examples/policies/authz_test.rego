# example guide-policy-tests
package authz_test

import data.authz

test_an_admin_can_delete if {
	authz.allow with input as {"method": "DELETE", "user": {"roles": ["admin"]}}
}

test_a_viewer_cannot_delete if {
	not authz.allow with input as {
		"method": "DELETE",
		"user": {"roles": ["viewer"]},
	}
}

test_a_viewer_can_read if {
	authz.allow with input as {"method": "GET", "user": {"roles": ["viewer"]}}
}
# example end
