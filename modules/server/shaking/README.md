# rego4k-server-shaking

`rego4k-server-shaking` shows what tree shaking does to a bundle of the decision server of [`modules/server`](../README.md),
before anybody deploys the shaken bundle. Tree shaking (`Bundle.shake` of [`rego4k-bundles-core`](../../bundles/core/README.md#tree-shaking))
keeps only the rules and the data that the entrypoints of a bundle can reach. The module gives its dry run
(`Bundle.shakeDryRun`) as JSON, and as a page in the browser.

The name of the module is the name of the concept in the bundles: the package `rego4k.bundles.shaking`. The module is
separate from the debugger because it answers another question. The debugger shows how a policy decides. This module
shows which parts of a bundle a decision can use.

## Contents

- `TreeShaking.module(bundles, path, frame)` is the module `shaking`. It adds the routes of the dry run to the contract
  of the server, and serves the tree shaking page below the path, by default `/shaking`. Its parameter `firstBundle`
  is the bundle that the page shows when its URL has no bundle. The default is the default bundle of the server. Its
  parameter `firstEntrypoints` gives the entrypoints that the page shakes then. If it is empty, the page shakes the
  default entrypoint of the bundle.
- `DryRunRoutes` (package `api`) are the routes of the dry run, and `DryRunBody` is the body of their response.
- `ShakingPage` (package `pages`) is the page, an http4k `HttpHandler`. It uses the components of the
  [debugger](../debugger/README.md): the explorer, the code view, `sources.css` and the `PageFrame`.

## An example

```kotlin
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) }, mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }))
DecisionServer(authentication, listOf(OpaApi.module(bundles), TreeShaking.module(bundles))).asServer(SunHttp(8181)).start()
```

The module `billing/policy.rego` of the bundle `billing` has two rules:

```rego
package billing

allow if input.amount < 100

audit if input.amount > 1000
```

Ask the server for the dry run of the bundle `billing`, for the entrypoint `billing/allow`:

```sh
curl 'localhost:8181/bundles/billing/v1/shaking?entrypoint=billing/allow'
```

The response tells, for each module and data file, which lines the shaken bundle keeps, deletes and adds. The rule
`audit` and the blank line above it are deleted:

```json
{"bundle": "billing", "entrypoints": ["billing/allow"], "builtins": ["lt"],
 "counts": {"keptLines": 3, "deletedLines": 2, "addedLines": 0, "keptFiles": 1, "removedFiles": 0},
 "removedFiles": [],
 "files": [{"path": "billing/policy.rego", "removed": false, "keptLines": 3, "deletedLines": 2, "addedLines": 0,
            "lines": [{"change": "kept", "text": "package billing", "row": 1, "shakenRow": 1}, ...],
            "shaken": "package billing\n\nallow if input.amount < 100\n"}]}
```

Open http://localhost:8181/shaking/?bundle=billing&entrypoint=billing/allow to see the same dry run in the browser.

## The API

See the approved OpenAPI description,
[`OpenApiApprovalTest.description.approved`](src/test/kotlin/rego4k/server/shaking/OpenApiApprovalTest.description.approved).
`OpenApiApprovalTest` compares the description of a server with only this module with it, with okeydoke. If the
description changes, the test fails and writes `OpenApiApprovalTest.description.actual` next to it. Examine the
difference, then rename the file to approve it.

- `GET /v1/shaking?entrypoint=<path>` gives the dry run of the default bundle, and
  `GET /bundles/{name}/v1/shaking?entrypoint=<path>` gives the dry run of the bundle with the name.
- An entrypoint has the form of `opa build -e`: `authz/allow` is `data.authz.allow`, and `authz` is the whole package.
  Give the parameter `entrypoint` one time for each entrypoint.
- On the page, the list of the entrypoints starts with the example entrypoints of the bundle: `entrypoints` in the
  `metadata` of its `.manifest` (`Manifest.exampleEntrypoints`, see [`rego4k-bundles-core`](../../bundles/core/README.md)).
  Without an entrypoint in the URL, the page shakes the first one. A bundle with none gets its first rule `allow`, or
  else its first entrypoint outside a test package.
- Each line has its `change` (`kept`, `deleted` or `added`), its `text`, its `row` in the original file and its
  `shakenRow` in the shaken file. A deleted line has no `shakenRow`, and an added line has no `row`.
- A file that the shaken bundle does not have is `removed`, and it has no `shaken` text.
- The shaken text is not always the original text with some lines deleted. For example, a shaken JSON data file writes
  again the objects above the kept values. Thus a line of the shaken text that is not a line of the original is added.
  See [A dry run](../../bundles/core/README.md#a-dry-run).
- The dry run shows the modules and the data files. The shaken bundle has no example inputs and, by default, no wasm
  modules. Its `.manifest` changes only if the bundle has wasm modules.
- A bundle that the server does not have gives 404 with OPA's error body. A request with no entrypoint, or with an
  entrypoint that has no rules and no data, gives 400 with the code `invalid_parameter` and the message of `Bundle.shake`.

## The page

The page has a form at the top: the bundle, and the field of the entrypoints. The field has these parts:
- A chip for each entrypoint that the page shakes. The button `×` of a chip removes the entrypoint.
- An input for a new entrypoint. It offers the packages and the rules of the bundle (`Bundle.entrypoints`). Press
  Enter or click `+` to add the entrypoint. The page ignores an entrypoint that it has already.
- The button **Shake**. It shakes the bundle for all the entrypoints, and it also adds the text of the input. If the
  field has no entrypoints, the button is disabled.

To add or remove an entrypoint does not shake the bundle. The page shakes it again when you click **Shake**. Below the
form, a status line shows the numbers of lines and files that tree shaking keeps, deletes, adds and removes, or the
error of `Bundle.shake`. The link **Link to this view** at its end is the URL of the page with the bundle, each
entrypoint, the file and the view.

The page has the layout of the debugger:
- On the left, the explorer of the files. A removed file is struck through. Click a file to show it.
- In the middle, the code view of the file. In the view **Dry run**, each deleted line is struck through and muted on a
  red background, and each added line has a green background and a `+` in place of its number. The view **Shaken**
  shows the text of the shaken file.
- On the right, the kept rules of the file, the counts, the builtins that the shaken bundle needs, and a legend of the
  marks. The panel **Kept rules** shows each rule of the file that the shaken bundle keeps, with its row, its first
  line, and the entrypoints that reach it (`Bundle.keptRules`). Thus it shows which entrypoint keeps each rule. It does
  not show this for the data.

`GET /shaking/?bundle=billing&entrypoint=billing/allow&file=1&view=shaken` opens the page with the bundle, the
entrypoints, the index of the file and the view. Give `entrypoint` one time for each entrypoint. The page sends each
action to a path relative to its own URL, so the URL must end with `/`. `Mount` redirects `/shaking` to `/shaking/`. The
server keeps no state: the signals of the page hold the bundle, the list of the entrypoints, the text of the input, the
file and the view.

To put the page in the navigation of your application, give the module a `PageFrame`, as for the debugger:
`TreeShaking.module(bundles, "/shaking", frame)`. The title of the page in the frame is `Tree shaking`. The
[demo](../../../demo/README.md) gives the debugger and this page the same frame.

## Limits

- The explorer shows a YAML data file at the root, with no colours, because the components of the debugger know only
  JSON data files.
- If a tar archive has two data files at one path, the dry run pairs the shaken files with the original files in their
  order. See `Bundle.shakeDryRun`.
- Each action shakes the bundle again. The `RegoCache` of the `Rego` of the bundles makes the compiles free.

## Tests

- `DryRunApiTest` asks for the dry run as JSON, and for the errors.
- `ShakingPageTest` clicks through the page in `DatastarWebDriver`: the first view, an entrypoint that the user adds,
  a duplicate, an entrypoint that the user removes, Shake with two entrypoints, an empty list, the link to the view, and
  the page in the frame of a host. The `BrowserTest` of the [demo](../../../demo/README.md) presses Enter in the input.
- `OpenApiApprovalTest` compares the OpenAPI description with the approved file.

## Dependencies

- [`rego4k-server-core`](../core/README.md) and [`rego4k-server-debugger`](../debugger/README.md) (`api`), for the
  bundles, the contract and the components of the page.
- `http4k-web-datastar` and `http4k-format-kondor-json`.
