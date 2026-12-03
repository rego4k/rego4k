package lib.roles

# A buyer can place orders.
is_buyer(user) if "buyer" in user.roles

# An admin can do anything.
is_admin(user) if "admin" in user.roles

# An auditor can read all orders.
is_auditor(user) if "auditor" in user.roles

# An admin can refund each order.
can_refund(user, _) if is_admin(user)

# The finance team can refund an order of the department of the user.
can_refund(user, order) if {
	"finance" in user.roles
	order.department == user.department
}
