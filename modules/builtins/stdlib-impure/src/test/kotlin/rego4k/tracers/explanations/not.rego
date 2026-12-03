# Not with a call, with a ref, and with a rule.
# query: data.app.p; data.app.q; data.app.r
# input: {"x": [1], "blocked": true}
package app

deny if input.blocked

p if not count(input.x) > 1

q if not input.missing

r if not deny
