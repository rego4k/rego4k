# The roles and the teams of the staff, from the token of the user.
package lib.roles

# True if the user has the role.
has_role(user, role) if role in user.roles

# An admin can do anything.
is_admin(user) if has_role(user, "admin")

# True if the user is a member of the team.
member_of(user, team) if team in user.teams

# True if the user is a member of one of the teams.
member_of_any(user, teams) if {
	some team in teams
	member_of(user, team)
}

# A contractor has an account that ends.
is_contractor(user) if has_role(user, "contractor")
