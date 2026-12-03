# Two rules give the same member of a partial set, for a ref with a key.
# query: data.d.q
package d

roles contains "admin"

roles contains "admin" if true

roles contains "dev"

q if roles["admin"]
