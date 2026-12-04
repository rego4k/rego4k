# The policies of a company platform

One bundle holds four decisions of a company platform: the HTTP API, the document store, the deployment pipeline and the refunds of the billing system. Each decision uses some rules of the shared libraries in `lib/`. Tree shaking for one decision removes the packages of the other decisions, the tests, and the rules and libraries that the decision does not use.

## The decisions

| Entrypoint | The caller | The libraries that it uses |
|---|---|---|
| `api/authz/decision` | The API gateway | `lib/roles`, `lib/text`, `lib/audit` |
| `documents/access/decision` | The document store | `lib/roles`, `lib/text`, `lib/calendar` |
| `deployments/approval/decision` | The deployment pipeline | `lib/roles`, `lib/calendar` |
| `billing/refunds/decision` | The support tool | `lib/roles`, `lib/money`, `lib/calendar`, `lib/audit`, and `masked` of `lib/text` through `lib/audit` |
| `api/authz/rate_limit` | The API gateway, when a user logs in | `has_role` of `lib/roles` |

The `.manifest` lists the five entrypoints in `metadata.entrypoints`. The tree shaking page offers them first, and the
page of the policy and the debugger use the first one. The tree shaking page opens with two entrypoints,
`api/authz/decision` and `deployments/approval/decision`. The two decisions share `has_role` of `lib/roles`, and each
decision keeps other rules. The panel **Kept rules** shows which decision keeps each rule. The name of each example starts with the package of its
decision, and its description names the entrypoint. `api/authz/rate_limit` takes the input of `api/authz/decision`.
The page of the policy evaluates `api/authz/decision` for each example. To evaluate another decision, open the
debugger and change the query, for example to `data.billing.refunds.decision`.

No decision uses `path_parts` of `lib/text`, or `cents` and `with_tax` of `lib/money`. Tree shaking always deletes them.
