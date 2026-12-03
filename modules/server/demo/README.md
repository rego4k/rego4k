# rego4k-server-demo

A demo of the decision server. It runs the server with all its modules (OPA's REST API, the signed decisions, the
debugger and the page of the OpenAPI descriptions) and 5 bundles that show real uses of Rego. Pages in the browser list the policies, show the files and the
example inputs of each policy, ask the server for the decision of an example, and open the debugger with an example.

The demo is an application, not a library. It has `published=false` in its `gradle.properties`, so it has no Maven
publication and the BOM does not name it. It is in `modules/server`, next to the modules that it shows, because it uses
them as an application does and because the checks of the library modules (the package tree, the unused code) also
apply to it.

## Run it

```sh
just demo                               # http://localhost:8181
./gradlew :server-demo:run              # the same
./gradlew :server-demo:run -Pport=9000  # another port
```

Open http://localhost:8181. Click **RBAC for an HTTP API**, then the example `carol-deletes-a-user`, then **Ask the
decision server**. The page of the decisions opens. It has the layout of the debugger: the examples on the left, the
input in the middle, and the decision on the right. Click **Decide** or press Ctrl+Enter. The page shows the response
of `POST /bundles/default/v1/data/httpapi/authz/decision`: `{"allow": true, "roles": ["viewer", "admin"]}`. Below it
is the signed decision: the in-toto statement that the server signed, with the output, the hashes of the input and
the bundle, and the principal `visitor`. Change the input, for example the user to `bob`, and decide again.

Click **Open in the debugger**. The debugger opens with the files of the bundle, the query
`decision := data.httpapi.authz.decision` and the input of the page. Press Ctrl+Enter, then F11 to step.

The other paths go to the decision server, so an OPA client works too:

```sh
curl -X POST localhost:8181/v1/data/httpapi/authz/decision -d '{"input": {"user": "alice", "method": "PUT", "path": "/reports/q3"}}'
curl localhost:8181/bundles
```

Gradle runs the demo in the directory of the module. The demo reads its bundles, its styles and its signing key from
`src/main/kotlin/rego4k/demo` (`DemoFiles`), so start `main` in that directory, also from an IDE. If the argument
gives no port, the demo uses the environment variable `PORT`, and then 8181.

## The distribution

`./gradlew :server-demo:installDist` writes the demo to `build/install/rego4k-demo`. The directory `files` holds a
copy of the files that the demo reads, without the Kotlin sources. The system property `rego4k.demo.files` tells the
demo to read them there, so the installed demo does not need the source tree:

```sh
REGO4K_DEMO_OPTS=-Drego4k.demo.files=build/install/rego4k-demo/files PORT=9000 build/install/rego4k-demo/bin/rego4k-demo
```

## Deploy to Heroku

The demo is for the container stack of Heroku, at https://demo.rego4k.dev. The image holds a JRE and the installed
distribution ([`Dockerfile`](Dockerfile)). The workflow [`demo`](../../../.github/workflows/demo.yml) deploys each push
to `main`:
1. It runs the tests of the demo and installs the distribution.
2. It builds the image and pushes it to the container registry of Heroku.
3. It releases the image with the Platform API of Heroku.
4. It examines `/health` and one decision of the deployed app.

The app does not use `heroku.yml` or a buildpack. Heroku does not run Gradle. Thus the image holds the jars that the
tests of the workflow used. To build the image on your computer, run `just demo-image`, then
`docker run --rm -p 8181:8181 rego4k-demo`.

A basic dyno has 512 MB. `JAVA_OPTS` in the `Dockerfile` gives the heap 300 MB and uses the serial collector. On
2026-12-03 the installed distribution, with these options, answered `GET /` 0.8 s to 2.6 s after the start, at a
load average of 16. Heroku stops a dyno that does not bind to `PORT` in 60 s. The resident memory was 177 MB after the
start and 213 MB after 400 requests to the pages and to the decision server.

Do these steps one time. They need the Heroku CLI (`heroku login`) and the GitHub CLI (`gh auth login`). The name of
the app here is `rego4k-demo`. If Heroku does not accept that name, use another name in each step.
1. Make the app on the container stack:
   ```sh
   heroku create rego4k-demo --stack container
   ```
2. Make an API key for GitHub Actions. An authorization does not expire, but `heroku auth:token` does. Copy the
   `Token` of the output:
   ```sh
   heroku authorizations:create --description "GitHub Actions: rego4k demo"
   ```
3. Give the key and the name of the app to the workflow:
   ```sh
   gh secret set HEROKU_API_KEY      # paste the token
   gh variable set HEROKU_APP --body rego4k-demo
   ```
4. Start the workflow, and wait until it passes. Later pushes to `main` start it.
   ```sh
   gh workflow run demo.yml
   gh run watch
   ```
5. Set the dyno type to basic. The memory options of the `Dockerfile` are for 512 MB.
   ```sh
   heroku ps:type web=basic -a rego4k-demo
   ```
6. Add the custom domain. The output gives the DNS target, for example `example-1234.herokudns.com`.
   `heroku domains -a rego4k-demo` shows it again.
   ```sh
   heroku domains:add demo.rego4k.dev -a rego4k-demo
   ```
7. At the registrar of `rego4k.dev`, add a DNS record: the type `CNAME`, the name `demo`, and the DNS target of
   step 6 as the value.
8. Turn on Automated Certificate Management. Heroku gets a certificate from Let's Encrypt for the domain when the DNS
   record of step 7 resolves. `heroku certs:auto -a rego4k-demo` shows the status.
   ```sh
   heroku certs:auto:enable -a rego4k-demo
   ```
9. Examine the demo:
   ```sh
   curl https://demo.rego4k.dev/health
   curl -X POST https://demo.rego4k.dev/v1/data/httpapi/authz/decision -d '{"input": {"user": "alice", "method": "GET", "path": "/reports/q3"}}'
   ```

To change the memory options, set `JAVA_OPTS` on the app, for example `heroku config:set JAVA_OPTS="-Xmx350m" -a
rego4k-demo`. The value replaces the value of the `Dockerfile`. The page `/lsp` of the deployed demo does not know the
path of a start script of the language server, so it tells the user to run `just lsp`.

## The language server

The tab **LSP** tells how to set up an editor for the language server. The editor starts the language server itself, on
its standard input and output. The language server does not connect to the demo. `./gradlew :server-demo:run` gives
the demo the path of the start script in the system property `rego4k.lsp.script`. Run `just lsp` to write the script.
If the demo does not know the path, for example in an IDE, the page tells you to run `just lsp`.

## The bundles

Each bundle is a directory in [`src/main/kotlin/rego4k/demo/bundles`](src/main/kotlin/rego4k/demo/bundles). It has its
modules, its data files, a `.manifest` and the example inputs `examples/<name>.input.json`. The `metadata` of the
manifest gives the title, the description and the path of the decision:

```json
{"roots": ["httpapi"], "metadata": {"title": "RBAC for an HTTP API", "description": "...", "decision": "httpapi/authz/decision"}}
```

| Bundle | Decision | Examples | It shows |
|---|---|---|---|
| `default` (directory `http-api`) | `httpapi/authz/decision` | `alice-reads-a-report`, `alice-edits-a-report`, `bob-reads-his-profile`, `carol-deletes-a-user`, `unknown-user` | RBAC: roles and permissions in `data`, `glob.match` on the path. It is the default bundle, so `/v1/data/...` serves it too. |
| `kubernetes` | `kubernetes/admission/review` | `compliant-pod`, `privileged-pod-from-docker-hub`, `init-container-without-limit` | A validating admission webhook: `deny` messages and the AdmissionReview response. |
| `documents` | `documents/filter/visible` | `engineer`, `finance-manager`, `auditor`, `contractor` | Data filtering: the policy gives the documents that the user can read, not yes or no. |
| `change-windows` | `changes/window/decision` | `standard-change`, `emergency-change`, `emergency-without-approval` | `time.now_ns`, `time.clock` and `time.weekday` in `Europe/London`. These builtins are provided, so the signed decision records the time and the version of the zone data. |
| `expenses` | `expenses/approval/decision` | `manager-approves`, `self-approval`, `over-the-limit`, `unknown-employee` | `http.send` to a staff directory. `StaffDirectory` answers in memory. `http.send` is impure, so the server does not sign the decision: the signed decision gives 500. |

To add a bundle, add a directory with a `.manifest` and its examples, and add its name in `DemoBundles`.

The bundles `http-api` and `expenses` have Rego tests, as a team writes them: `policy_test.rego` (with test cases for
the permissions) and `approval_test.rego` (with `http.send` replaced by `with`). Run them with
`just test-rego -b modules/server/demo/src/main/kotlin/rego4k/demo/bundles/http-api`, or with `opa test -b`. The
debugger offers the input of each test as an example.

## The pages

`PolicyPages` writes the pages with kotlinx.html. The buttons use Datastar, as the debugger does, with the Datastar
client of the debugger (`/debugger/datastar.js`):

| Request | Response |
|---|---|
| `GET /` | The list of the policies. |
| `GET /policies/{name}` | The page of a policy: its files, its examples and the first example. |
| `POST /policies/{name}/examples/{example}` | Datastar: choose an example. The response replaces the element `example`. |
| `POST /policies/{name}/files/{path}` | Datastar: show the file with the path in the code view. The response replaces the element `files`. |
| `GET /policies/{name}/decisions?example={example}` | The page of the decisions, with the input of the example. The link **Ask the decision server** opens it. |
| `POST /policies/{name}/decisions` | Datastar: the decision and the signed decision of the input in the signals, from the decision server. If the input is not JSON, the page shows the error and does not call the server. |
| `POST /policies/{name}/decisions/examples/{example}` | Datastar: copy the example into the signal `input`. |
| `POST /policies/{name}/api/texts/input` | Datastar: the errors of the input after a change, for the editor of the debugger (`textEditor`). |
| `/debugger/` | The debugger of `DebuggerModule`, inside the navigation of the demo (`DEBUGGER_FRAME`). |
| `GET /lsp` | How to set up VS Code, Neovim, IntelliJ IDEA, Helix and Emacs for the language server of [`rego4k-server-lsp`](../lsp/README.md). The link **LSP** of the navigation opens it. |
| `GET /openapi` | The OpenAPI descriptions of the server and of the debugger (`ApiDocs` of [`rego4k-server-docs`](../docs/README.md)), inside the navigation of the demo (`DOCS_FRAME`). The link **OpenAPI** of the navigation opens it. |
| Each other path | The decision server, for example `/v1/data/...`, `/bundles/{name}/v1/signed/data/...` and `/openapi.json`. |

The pages get the files of a bundle from `ServerCatalog`, the catalog that the debugger also uses. The page of a policy
shows the files with the parts of the debugger: its explorer and its code view, read-only, with the colours of Rego
and JSON. The example input and the decisions are coloured JSON. Each page writes `sources.css` of the debugger
(`sourceStyles`) before `demo.css`, so the demo has the colours of the debugger in a light and a dark theme. A link to the debugger
is `/debugger/?bundle=<name>&query=<query>&input=<input>`, so the debugger opens the same bundle with the same input.

The page of the decisions has the layout of the debugger: the class `ide` of `sources.css`. It fills the window below
the navigation, and each column scrolls in its own box. Its parts are the parts of the debugger: the explorer with the
examples, and the JSON editor (`textEditor`) of the input. The input is in the Datastar signal `input`, so the page has
no state on the server. The link to the debugger is a form with the field `input`, which has the signal `input`. Thus
the debugger opens with the input as it is on the page.

The demo authenticates nobody. Each signed decision names the principal `{"issuer": "rego4k-demo", "subject": "visitor"}`.
The signing key in `src/main/kotlin/rego4k/demo/keys` is the test key of `rego4k-signing-verifier`. It is not a secret.
Its root certificate is `root.pem` of the tests of `rego4k-signing-verifier`.

## Tests

`DemoTest` drives the pages with `DatastarWebDriver` of http4k: the list of the policies, the page of a policy, a click
on an example, and the debugger with an example (it steps to the result). On the page of the decisions, it examines
the examples, the decision and the signed decision, an edited input, an input that is not JSON, the decision of the
policy with `http.send`, which the server does not sign, and the link to the debugger with the edited input. It also opens the page of the OpenAPI
descriptions and the page of the language server from the navigation.

`DemoBundlesTest` runs the Rego tests of the bundles as JUnit tests, with [`rego4k-testing-junit`](../../testing/junit/README.md).
