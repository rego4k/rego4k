# rego4k-server-docs

`rego4k-server-docs` serves an HTML page that shows the OpenAPI descriptions of the decision server of
[`modules/server`](../README.md). It is the module `docs` of the server. The page shows each operation with its
parameters, its request body, its responses, their schemas and their examples. The page has a link to the JSON of each description.

It is a separate module because it renders HTML with kotlinx.html. A server that does not show the page does not need
kotlinx.html.

## Use it

```kotlin
val server = DecisionServer(
    authentication,
    listOf(
        ApiDocs.module(listOf("/openapi.json", "/debugger/openapi.json")),
        OpaApi.module(bundles),
        DebuggerModule.module(bundles, "/debugger"),
    ),
)
```

- `GET /openapi` is the page. `ApiDocs.module(descriptions, path)` chooses another path.
- `GET /openapi.json` stays where it is. OPA's clients and the OpenAPI tools read it, so the page has a path of its own.
- The page reads each description from the modules after it in the list of the server, at each request. Put the module
  first. If a description is not there, the page fails with the status of the description.
- The page is behind the authentication filter of the server, as the descriptions are.
- The links to the JSON are relative, so the page also works below a `Mount`.
- `DocsFrame` writes the document around the page, for example the navigation of a host application, as `PageFrame`
  does for the debugger. `DocsFrame.DEFAULT` is a page with only the descriptions.

## Why a page of our own

The page has no JavaScript and loads nothing from other hosts. It works offline, and it sends no request of the user to
a CDN. We examined the viewers of http4k 6.61.0.0:
- `swaggerUiLite` of `http4k-api-openapi` loads Swagger UI 5.32.14 from `cdn.jsdelivr.net` in the browser of the user.
  The version is pinned, with subresource integrity. But each user of the page sends a request to the CDN, and the
  page fails offline.
- `redocLite` of `http4k-api-openapi` loads `redoc/latest` from `cdn.redoc.ly`, and fonts from Google. The version is
  not pinned, and the script has no subresource integrity.
- `http4k-api-ui-swagger` and `http4k-api-ui-redoc` serve the assets from a webjar: `org.webjars:swagger-ui` 5.32.14
  (a jar of 1.2 MB) or `org.webjars:redoc` 2.5.1 (a jar of 1.5 MB). Each is a large JavaScript application with its
  own dependencies and its own CVEs.

The page of this module is 374 lines of Kotlin, with the KDoc. It uses kotlinx.html, which the debugger also uses, and the JSON
of `rego4k-core`.

## Packages

- `rego4k.server.docs`: `ApiDocs`, the module.
- `descriptions`: the parts of an OpenAPI description that the page shows: `Description`, `Operation`, `Parameter`,
  `MediaType`, `ApiResponse` and `Schema`. A reference to a schema of the components is replaced by that schema.
- `pages`: the HTML of the page, and `DocsFrame`.

## Tests

`ApiDocsTest` runs a server with two descriptions. It examines the status, the content type, the links to the JSON and
the paths on the page. It reads the page with `DatastarWebDriver`: the list of the operations, the parameters, an
example, and a schema that refers to itself. It also serves the page below a `Mount`.

## Dependencies

- [`rego4k-server-core`](../core/README.md) (`api`).
- kotlinx.html (`org.jetbrains.kotlinx:kotlinx-html-jvm`, `api`), which depends only on the Kotlin standard library.
- For the tests only: `http4k-testing-webdriver-datastar`.
