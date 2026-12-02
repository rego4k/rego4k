package authz

default allow := false

allow if input.user in data.admins

users contains u if some u in data.admins

fail := 1 / 0 if input.divide

conflict := 1 if input.x

conflict := 2 if input.x

# An impure builtin: the rules of a named zone come from the time zone data.
epoch_date := time.date([0, "Europe/Paris"])
