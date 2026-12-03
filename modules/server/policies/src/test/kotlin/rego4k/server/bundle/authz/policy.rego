package authz

default allow := false

allow if input.user in data.admins

users contains u if some u in data.admins

fail := 1 / 0 if input.divide

conflict := 1 if input.x

conflict := 2 if input.x

# A provided builtin: the rules of a named zone come from the time zone data. The decision records its version.
epoch_date := time.date([0, "Europe/Paris"])

# An impure builtin: it asks the DNS of the host. An IP address needs no lookup, so OPA and rego4k give the same value.
loopback := net.lookup_ip_addr("127.0.0.1")
