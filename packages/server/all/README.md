# rego4k-server-all

`rego4k-server-all` is the default decision server: it depends on all the modules of the server. Now it holds no code.
The next step of the division of the server gives it a `main` that runs all the modules.

## Dependencies

- [`rego4k-server-policies`](../policies/README.md) (`api`).
- [`rego4k-server-signing`](../signing/README.md) (`api`).
- [`rego4k-server-debugger`](../debugger/README.md) (`api`).
