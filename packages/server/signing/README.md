# rego4k-server-signing

`rego4k-server-signing` will hold the signed decisions of the decision server: `POST /v1/signed/data/{path}`, and the
same route below `/bundles/{name}`. Now these routes are in [`rego4k-server-policies`](../policies/README.md). The next
step of the division of the server moves them here.

## Dependencies

- [`rego4k-server-policies`](../policies/README.md) (`api`).
