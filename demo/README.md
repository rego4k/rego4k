# The demo of rego4k

A demo of the decision server. It runs the server with all its modules (OPA's REST API, the signed decisions, the
debugger, the tree shaking page and the page of the OpenAPI descriptions) and 7 bundles that show real uses of Rego. Pages in the browser list the policies, show the files and the
example inputs of each policy, ask the server for the decision of an example, open the debugger with an example, and
show what tree shaking does to a bundle for its decision. With a directory, the demo shows the bundles of a team, and
its pages can change them (see "Your own bundles").

The demo is an application, not a library, so it is at the top of the repository, next to `modules`. The build does
not publish it, and the BOM does not name it. It uses the modules of `modules/server` as any application does.

## Run it

```sh
just demo                          # http://localhost:8181, the built-in bundles
./gradlew :demo:run                # the same
./gradlew :demo:run -Pport=9000    # another port
just demo policies                 # the bundles of the directory policies (see "Your own bundles")
just demo policies 9000            # the same, on another port
./gradlew :demo:run --args="$PWD/policies --port 9000 --host 0.0.0.0"
```

The arguments of `main` are `[<dir>] [--port <port>] [--host <host>]` and the keys of upstreams (`Options`, see
[Signed input from an upstream](#signed-input-from-an-upstream)). `just demo` makes the path of the
directory absolute, because Gradle runs the demo in the directory of the module. Give `./gradlew` an absolute path.

Open http://localhost:8181. Click **RBAC for an HTTP API**, then the example `carol-deletes-a-user`, then **Ask the
decision server**. The page of the decisions opens. It has the layout of the debugger: the examples on the left, the
input in the middle, and the decision on the right. Above the input is the description of the example,
`examples/carol-deletes-a-user.md`, as Markdown. The list **Bundle** above the examples opens the decisions of
another bundle, with its first example. Click **Decide** or press Ctrl+Enter. The page shows the response
of `POST /bundles/default/v1/data/httpapi/authz/decision`: `{"allow": true, "roles": ["viewer", "admin"]}`.
Change the input, for example the user to `bob`, and decide again.

Turn on **Only pure builtins**, and click **Decide** again. The page also evaluates the decision with
`Rego(..., pure = true)` (`PureDecisions`): an engine with only the pure and the provided builtins. For the policy
**Expense approval with http.send**, the engine does not compile the bundle, because it has no `http.send`. The page
shows the error of the engine below the decision of the server, which has all the builtins. For the other policies,
the two decisions are the same. `time.now_ns` in **Change windows** is a provided builtin, so a pure engine accepts it.

### Signed decisions

At the top of the page, the choice **Unsigned** or **Signed** opens the other page of the decisions, with the same
bundle and the same example. `/signed-decisions` opens the signed decisions of the first bundle. Click **Signed**, then
**Decide**. The page shows the response of `POST /bundles/default/v1/signed/data/httpapi/authz/decision`: the in-toto
statement that the server signed, with the output, the hashes of the input and the bundle, and the principal `visitor`.

Click **Verify** below the signed decision. The page verifies the DSSE envelope with `rego4k-signing-verifier`
(`DemoKeys`): the signature, and the certificate chain to the root certificate in `keys/demo-root.pem`. It shows the
key ID, the certificate, the principal and the timestamp. It also compares the digests of the statement with the input
on the page, the data of the bundle and the bundle that the server hosts. If you change the input after **Decide**,
the input digest does not match. The page also gives the envelope, the canonical input and the public key as files, and
the command of cosign v2 that verifies them:

```sh
cosign verify-blob-attestation --key demo.pub --signature decision.json \
  --type https://rego4k.dev/decision/v2 --insecure-ignore-tlog=true input.json
```

The page keeps the envelope in the Datastar signal `envelope`, so the server keeps no state.

Above **Decide**, the choice **Values of the signed decision** has **Hashes only** (the default) and
**With values: the input and the policy source**. With values, the page asks for the signed decision with `?include=input,policy`, and the
statement holds the input and the `.rego` files of the bundle. **Verify** shows the values in the fact **Values**. The
demo allows these values with `Inclusions(allowInputInAttestations = true, dangerouslyAllowPolicyInAttestations = true)`
(`DEMO_INCLUSIONS`), because its pages show each policy to every visitor. It does not allow the data: the demo is public, and a
server with real data must not show it to each visitor. The page says this below the choice.

### Signed input from an upstream

An upstream system can sign the input that it sends, and the signed decision then holds the signed input (see "Signed
input from an upstream" in the [README of `rego4k-server-signing`](../modules/server/signing/README.md)). Give the
demo the public keys of the upstreams, with the flags of `rego4k run --server`:

```sh
./gradlew :demo:run --args="--upstream-key billing=$PWD/billing.pub --upstream-algorithm ES256"
```

- `--upstream-key <key id>=<PEM file>` is a key of an upstream. The flag can occur more than one time.
- `--upstream-algorithm <algorithm>` is the algorithm of the keys, for example `ES256`.
- Without the flags, the environment variables `UPSTREAM_KEYS` (the values of `--upstream-key`, separated by spaces)
  and `UPSTREAM_ALGORITHM` give the keys. On Heroku, set them with `heroku config:set`, as a config var. The files of
  the keys must be in the image.

With keys, the page of the signed decisions has the field **Signed input**. Paste the envelope of the upstream into it, for
example the output of `rego4k sign-input httpapi/authz/decision -i input.json --signing-key billing.key
--signing-algorithm ES256 --signing-key-id billing`, and click **Decide**. The signed decision then holds the signed
input. The signed input is optional: with an empty field, the server signs a decision with no signed input. Thus the
examples still work. If the envelope is not valid, the signed decision gives 400 with the reason. Without keys, the
page has no field, and the server ignores a signed input.

Click **Open in the debugger**. The debugger opens with the files of the bundle, the query
`decision := data.httpapi.authz.decision` and the input of the page. Press Ctrl+Enter, then F11 to step. The panel on
the left has two tabs: **Bundles** loads another bundle, and **Files** chooses a file of the bundle. The arrow at the
top of the panel closes it, and the code then gets its width. The tabs and the arrow are parts of the debugger, so each
application that hosts the debugger has them.

Go back to the list, and click **Order approval with a shared library**, then **Show tree shaking for the decision**.
The tree shaking page opens with the bundle `orders` and the entrypoint `orders/approval/decision`. The explorer strikes
through the files that tree shaking removes: the unused module `lib/strings.rego` and the tests. The code view strikes
through each line that tree shaking deletes, for example the rule `can_read` and the functions of `lib/money.rego` that
the decision does not call. Click **Shaken** to see the text of the shaken file. On the right are the counts, the
builtins that the shaken bundle needs, and a legend.

Click **Tree shaking** in the navigation. The page opens on the bundle `platform`, with four decisions of a company
platform and shared libraries in `lib/`. It shakes the bundle for two entrypoints, `api/authz/decision` and
`deployments/approval/decision`, which show as chips in the field. The explorer strikes through the packages of the
other decisions, the tests and `lib/money.rego`. Click `roles.rego`. The panel **Kept rules** shows that the two
decisions keep `has_role`, that only the API keeps `is_admin`, and that only the deployments keep `member_of`. The code
view strikes through the functions that no decision of the two uses. The API alone keeps `lib/text.rego` and
`lib/audit.rego`, and the deployments alone keep `lib/calendar.rego`.

Click `×` on the chip `deployments/approval/decision`, then **Shake**. Now the page removes `lib/calendar.rego` and the
package `deployments`. Type `billing/refunds/decision` in the field, or choose it from the list, press Enter, and click
**Shake**. Now the page also keeps `lib/money.rego`. **Link to this view** gives the URL of the page with each
entrypoint.

The other paths go to the decision server, so an OPA client works too:

```sh
curl -X POST localhost:8181/v1/data/httpapi/authz/decision -d '{"input": {"user": "alice", "method": "PUT", "path": "/reports/q3"}}'
curl localhost:8181/bundles
```

The demo reads its built-in bundles, its styles, its signing key and the design system from one directory
(`DemoFiles`). The task `demoFiles` writes that directory, and the system property `rego4k.demo.files` gives it to the
demo. `./gradlew :demo:run` and the tests set the property. To start `main` from an IDE, run
`./gradlew :demo:demoFiles`, and give the directory in `build/demo-files` with
`-Drego4k.demo.files=<path>`. If the arguments give no port, the demo uses the environment variable `PORT`, and then
8181.

Each screen links to its docs on rego4k.dev, in a line below the navigation, for example "→ How the debugger works".
The page of the signed decisions links to the page of their format. All the links are in `DocsLinks`, so a change of the site
needs one change in the demo. `DocsLinksTest` reads the pages of the site in `site/content/pages`, and fails if a page
or a heading of a link does not exist.

The navigation of each page has a control of the theme: **Light**, **Dark** and **System**. It is the web component
`<theme-switch>` of the debugger (`Themes` in `rego4k.debugger.scripts`), with a button for each choice
(`themes/ThemeChoice.kt`). The theme is the attribute `data-theme` on `<html>`, as on rego4k.dev, and the browser
keeps the choice in `localStorage` with the key `rego4k-theme`. **System** removes the choice, and the theme follows
`prefers-color-scheme`. Before the first paint, a small inline script in the `head` (`Themes.FIRST_PAINT`) sets the
theme. The Content-Security-Policy allows that script by its SHA-256, which the demo computes from the text of the
script. The tokens of the site and of the server modules (`pages/tokens.css`) follow the attribute, so the editors, the code views
and the panels change too.

The footer of each page names the modules of rego4k that the demo is built from, each as a chip that links to its
section on https://rego4k.dev/docs/modules/. The list is `DocsLinks.MODULES`. `DocsLinksTest` checks that it is the
list of the projects in the `dependencies` of `build.gradle.kts`, so add a module to both.

## The distribution

`./gradlew :demo:installDist` writes the demo to `build/install/rego4k-demo`. The directory `files` holds the
files that the demo reads: the files of `src/main/kotlin/rego4k/demo` without the Kotlin sources, and the design system
in `files/design-system`. The system property `rego4k.demo.files` tells the demo to read them there, so the installed
demo does not need the source tree:

```sh
REGO4K_DEMO_OPTS=-Drego4k.demo.files=build/install/rego4k-demo/files PORT=9000 build/install/rego4k-demo/bin/rego4k-demo
```

The task `demoFiles` copies these files. `run`, the tests, the distribution and the image use its output.

## The image

The workflow [`demo`](../.github/workflows/demo.yml) deploys the demo to https://demo.rego4k.dev, on the container
stack of Heroku. The Gradle plugin [Jib](https://github.com/GoogleContainerTools/jib) builds the image without Docker
(see `build.gradle.kts`). The image is `eclipse-temurin:21-jre` with the jars of the runtime classpath in `/app/libs`,
the classes in `/app/classes` and the files of `demoFiles` in `/app/files`. Its entrypoint runs `java` with
`-Drego4k.demo.files=/app/files` and the main class `rego4k.demo.MainKt`.

| Command | Result |
|---|---|
| `./gradlew :demo:jibBuildTar` | The image in `build/jib-image.tar`, for `docker load`. Docker is not necessary. |
| `./gradlew :demo:jibDockerBuild` | The image `rego4k-demo` in the local Docker. Run it with `docker run --rm -p 8181:8181 rego4k-demo`. |
| `./gradlew :demo:jib -Djib.to.image=<registry>/<repository>` | Jib pushes the image. The password of the registry is the environment variable `HEROKU_API_KEY`. |
| `just demo-image` | `jibDockerBuild` if Docker is installed, otherwise `jibBuildTar`. |

Each task also writes the ID of the image, which is the digest of its configuration, to `build/jib-image.id`. The
workflow releases the image with this ID. Two builds of the same commit give the same image digest, because Jib gives the
files and the image fixed times. The tasks of Jib 3.5.5 do not support the configuration cache, so a build
with one of them does not use the configuration cache.

A basic dyno has 512 MB. The image sets `JAVA_TOOL_OPTIONS` to `-Xmx300m -Xss512k -XX:MaxMetaspaceSize=128m
-XX:+UseSerialGC -XX:CICompilerCount=2`, so the heap gets 300 MB and the JVM uses the serial collector. The JVM reads
`JAVA_TOOL_OPTIONS`, and the options on the java command line win over it. Thus the memory options are not on the
command line. At the start, the JVM writes `Picked up JAVA_TOOL_OPTIONS: ...` to the log.

The java command is the image's command (`CMD`), and the image keeps the entrypoint of the base image. Heroku runs the
command of the image as the arguments of the entrypoint. With Jib's default, the java command is the entrypoint, so
Heroku gave the demo `java ...` as its arguments, and the demo stopped because its port was "java".

To change the options, set a config var with the same name. Its value replaces all the options, so give each option
that you want to keep:

```sh
heroku config:set JAVA_TOOL_OPTIONS="-Xmx350m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:CICompilerCount=2" -a rego4k-demo
```

On 2026-12-03 the layers of the image ran with a local JRE 21 and these options. The demo answered `/health` 0.55 s
after the start, at a load average of 1.5. Its resident memory was 177 MB. Heroku stops a dyno that does not bind to
`PORT` in 60 s. The layers of the demo have 8.7 MB, and the base image adds the JRE.

## Your own bundles

Give the demo a directory, and it shows the bundles in its directory `bundles/` instead of the built-in bundles. Then
a team can use the pages of the policies, the decisions, the debugger and tree shaking on its own policies:

```text
policies/
  bundles/
    default/                  the default bundle, at the paths of OPA's API, for example /v1/data
      rego/                   an OPA bundle directory: `opa build rego` and `opa test rego` read it
        .manifest             optional: the roots, the revision, and metadata.entrypoints
        payments/
          policy.rego
          policy_test.rego
          data.json           a data file, at any depth, as in an OPA bundle (also data.yaml)
      examples/
        small-payment.json    an example input
      README.md               the title (the first heading "# ") and the description (the paragraph after it)
    legacy/
      bundle.tar.gz           a built bundle, as `opa build` writes it: read-only in the demo
      examples/
        old-request.json      the examples and the README are next to it, or inside it
```

These are the rules:

- Each directory below `bundles/` is a bundle with the name of the directory. A name that starts with `.` is not a
  bundle. The bundle `default` is the default bundle of the server. If there is no directory `default`, the default
  bundle is empty.
- A bundle has one of two forms. The directory `rego/` holds loose files, and the demo can change them. The file
  `bundle.tar.gz` is a built bundle, and the demo cannot change it. A directory with both forms, with no form, or
  with a `.rego` file next to `rego/` stops the demo at the start, with an error that names the directory.
- `rego/` is an OPA bundle directory. It can have subdirectories: the path below `rego/` is the path of a file in the
  bundle. The data files and the `.manifest` are where OPA reads them, so `opa build rego` makes the same bundle.
- The examples are `examples/<example>.json`, next to `rego/`. The debugger shows each one as the example input
  `examples/<example>.input.json`, the convention of `Bundle.exampleInputs`. A built bundle can hold its examples
  inside it, as `examples/<example>.input.json`, and its README at its root.
- An example can have a description in Markdown, `examples/<example>.md` next to `examples/<example>.json`. The
  debugger shows it with the example (see `Bundle.exampleDescriptions`). OPA ignores the file.
- The title and the description on the pages come from `README.md`. The decision is the first of `metadata.entrypoints` of the
  `.manifest`, for example `"payments/allow"`. Without it, the decision is the package of the first module.
- If a bundle cannot be read or compiled at the start, the demo does not start, and it prints the error with the
  path of the bundle.

### Changes

- **Save.** In the debugger, the button **Save** (Ctrl+S) writes each file that the user changed. It writes the file
  that the page read, or a new file below `rego/`. A new example input `examples/<example>.input.json` goes to
  `examples/<example>.json`. The page keeps the hash of each file when it opens the bundle (see "Save the files" in
  the [debugger](../modules/server/debugger/README.md)). If the file on the disk does not have that hash now, another
  editor changed it, and the demo writes no file. The status line tells which file changed, and the page keeps the
  edit. A JSON document in another format is the same file. Save also deletes the file of each file that the user
  deleted or renamed on the page. It cannot write or delete a YAML data file.
- **New, rename and delete.** The tab **Files** of the debugger adds, renames and deletes files. Save writes a new or
  renamed file as it writes a changed file, and deletes the old file on the disk. A built bundle has no Save, so its
  changes stay on the page.
- **Atomic writes.** The demo writes a new file next to the file, then renames it. Thus a reader never reads a file
  that is half written.
- **Reload.** After a save, the decision server reloads the bundle. If the bundle does not compile, the server keeps
  its last policy, and the status line tells the error. The pages read the files from the disk at each request, so
  they show the saved text, even when it does not compile. The tree shaking page shakes the policy of the server.
- **The watch.** One time each second, the demo compares the modification time and the size of each file of each
  bundle (`DirectoryWatch`). It reloads each bundle that another editor changed, and hosts each new bundle. It prints
  each error. It does not use the `WatchService` of the JDK, because on macOS that service examines the files only
  each 10 s.
- **New bundles.** The list of the policies has a field and the button **Create**. The demo makes
  `bundles/<name>/rego/policy.rego` with a starter policy in the package `<name>` (with `_` for `-`),
  `examples/example.json` and `README.md`, and the server hosts the bundle. The name is lower-case letters, digits
  and `-`, with a letter first.
- **New files and examples.** In the debugger, **+ Module** adds a module. Give it a path, and click **Save**. The page
  of the decisions has the field and the button **Save as example**. They save the input as `examples/<example>.json`.

### Safety

- The demo writes only below the directory of a bundle. It examines each path from the browser before it writes. It
  refuses an absolute path, `\`, an empty name, `.`, `..`, and a path through a symbolic link or to one
  (`InsidePaths`).
- With a directory, the demo listens only on `localhost`, because anybody who can open its pages can change the files.
  `--host 0.0.0.0` makes it listen on all the addresses. Use it only on a network that you trust.
- Without a directory, the demo shows its built-in bundles, read-only, and it listens on all the addresses. The
  deployed demo on Heroku runs so. The debugger can still change, add, rename and delete files, but only on the page:
  it has no **Save**.

## Limits

The demo on https://demo.rego4k.dev is on the internet, on one basic dyno of Heroku: 512 MB, and a heap of 300 MB.
Anybody can send a policy, a query and an input to it. Heavy traffic is acceptable, but one request must not stop the
demo. `DemoLimits` (`limits/`) holds the numbers.

- **A budget for each evaluation:** 2 s and 100000 steps (see "The budget of an evaluation" in the README of
  [core](../modules/core/README.md)). The debugger, the decisions, the signed decisions and the REST API have it. On
  2026-12-04, the decision of each example of the built-in bundles used at most 354 steps and 1 ms. A step makes at
  most a few values, so the steps also limit the memory of one evaluation. If an evaluation uses more, the page shows
  the error `eval_cancel_error`, and the REST API gives it in `errors`.
- **A cache with a limit:** the debugger compiles the modules of each page. The cache of compiled policies keeps at
  most 200 policies and 32 MiB.
- **A limit of the size of a request:** `RequestSizeLimit` of `rego4k-server-core` gives 413 for a body of more than
  256 KiB. It reads at most the limit, also from a request without a `Content-Length`. http4k 6.61 has no filter for
  the size of a request, and its `SizeLimitedInputStream` is internal.
- **A limit of the requests of each client:** 300 requests in each 10 s (`ClientRateLimit`). Above it, a client gets
  429 with `Retry-After`. Each step of the debugger is a request, so the limit is high. Each client has a `RateLimiter` of resilience4j, and http4k's `ResilienceFilters.RateLimit`
  (`http4k-ops-resilience4j`) applies it. The demo keeps the limiters of at most 10000 clients in memory, and forgets
  the client with the earliest request. The server keeps no other state. A limiter in memory is correct for one
  dyno: with two dynos, each gives a client the full limit.
- **The address of a client:** behind the router of Heroku (`DYNO` is set), the address is the last address of
  `X-Forwarded-For`. The router adds the address that connected to it at the end, after any value that the client
  sent. Thus a client cannot choose its address. Without Heroku, the address is the address of the connection
  (`ClientAddress`).
- **A limit of the requests at the same time:** http4k's `ResilienceFilters.Bulkheading` with a `Bulkhead` of
  resilience4j lets 4 requests run at the same time. A request waits at most 2 s for a place, and then gets 503 with
  `Retry-After`. 4 evaluations of 100000 steps use much less than the heap.
- **No limits for the static files:** the scripts, the styles, the fonts and the images do not count for the rate limit
  and need no place. If the demo rejects a script, each button of the page is dead until a reload.
- **No output in the log:** the output of `print` of a policy does not go to the log of the server. The debugger
  shows it below the status line. OPA's API of the decision server drops it, because its responses have no place for it.
- **Crawlers:** `GET /robots.txt` disallows the debugger, tree shaking, the pages of the decisions and the REST API
  (`Robots`). Each visit there evaluates a policy and gives a page that nobody needs in a search. These pages also have
  `<meta name="robots" content="noindex">`. The list of the policies and the page of each policy stay open.
- **Security headers:** each response has `Content-Security-Policy`, `X-Content-Type-Options: nosniff` and
  `Referrer-Policy: strict-origin-when-cross-origin` (`SecurityHeaders`). The policy lets the pages load only the
  files of the demo, the stylesheet and the fonts of Fontshare, and no other site can show the demo in a frame
  (`frame-ancestors 'none'`). Datastar makes a function from each `data-*` attribute, so scripts need
  `'unsafe-eval'`. The only inline script is the script of the theme in the `head`, and the policy allows it by its
  SHA-256, with no `'unsafe-inline'` for scripts. http4k 6.61 has no filter for these headers, so the demo has a small one.
- **No CORS and no check of the origin:** the demo sends no CORS headers, and it does not reject requests from other
  origins. A client can send any `Origin`, and the REST API is for scripts too, so a check of the origin gives no
  protection.
- **Limits of the editors:** the debugger takes at most 100 files, and 64 KiB in one file, the input or the query
  (`EditorLimits`). Above them, the page tells why, and the debugger does nothing.

## The built-in bundles

The built-in bundles are in [`src/main/kotlin/rego4k/demo/bundles`](src/main/kotlin/rego4k/demo/bundles), in the
layout of "Your own bundles", so the demo has one way to read bundles. The pages cannot change them. To change them in
the demo, start it on their directory: `just demo demo/src/main/kotlin/rego4k/demo`.

| Bundle | Decision | Examples | It shows |
|---|---|---|---|
| `default` | `httpapi/authz/decision` | `alice-reads-a-report`, `alice-edits-a-report`, `bob-reads-his-profile`, `carol-deletes-a-user`, `unknown-user` | RBAC: roles and permissions in `data`, `glob.match` on the path. It is the default bundle, so `/v1/data/...` serves it too. |
| `kubernetes` | `kubernetes/admission/review` | `compliant-pod`, `privileged-pod-from-docker-hub`, `init-container-without-limit` | A validating admission webhook: `deny` messages and the AdmissionReview response. |
| `documents` | `documents/filter/visible` | `engineer`, `finance-manager`, `auditor`, `contractor` | Data filtering: the policy gives the documents that the user can read, not yes or no. |
| `change-windows` | `changes/window/decision` | `standard-change`, `emergency-change`, `emergency-without-approval` | `time.now_ns`, `time.clock` and `time.weekday` in `Europe/London`. These builtins are provided, so the signed decision records the time and the version of the zone data. |
| `orders` | `orders/approval/decision` | `within-the-limit`, `over-the-limit`, `not-a-buyer` | Tree shaking: a shared library (`lib/roles.rego`, `lib/money.rego`, `lib/strings.rego`) of which the decision uses a few rules, a rule `can_read` that the decision does not use, and data (`tax`, `suppliers`) that it does not read. Open the tree shaking page from the page of the policy. |
| `platform` | `api/authz/decision` | `api-alice-reads-a-report`, `api-alice-restarts-a-service`, `billing-heidi-refunds-an-order`, `billing-heidi-refunds-over-the-limit`, `deployments-grace-deploys-checkout`, `deployments-grace-deploys-in-the-freeze`, `documents-erin-reads-a-shared-roadmap`, `documents-frank-reads-the-handbook` | Tree shaking: four decisions in one bundle (`api/authz`, `documents/access`, `deployments/approval`, `billing/refunds`), each with its own entrypoint, the rule `api/authz/rate_limit`, and shared libraries (`lib/roles`, `lib/text`, `lib/calendar`, `lib/money`, `lib/audit`). Each decision uses some rules of some libraries. The tree shaking page opens on this bundle, with the entrypoints `api/authz/decision` and `deployments/approval/decision`. The page of the policy evaluates `api/authz/decision`, so the examples of the other decisions give a denial there. Open the debugger with the query of their entrypoint. |
| `expenses` | `expenses/approval/decision` | `manager-approves`, `self-approval`, `over-the-limit`, `unknown-employee` | `http.send` to a staff directory. `StaffDirectory` answers in memory. `http.send` is impure, so the server does not sign the decision: the signed decision gives 500. |

To add a built-in bundle, add a directory in this layout.

The bundles `default`, `expenses`, `orders` and `platform` have Rego tests, as a team writes them: `policy_test.rego`
(with test cases for the permissions), `approval_test.rego` of `expenses` (with `http.send` replaced by `with`),
`approval_test.rego` of `orders`, and a `policy_test.rego` for each decision of `platform`. Run them with `just test-rego -b demo/src/main/kotlin/rego4k/demo/bundles/default/rego`,
or with `opa test -b`. The debugger offers the input of each test as an example.

## The pages

`PolicyPages` writes the pages with kotlinx.html. The buttons use Datastar, as the debugger does, with the Datastar
client of the debugger (`/debugger/datastar.js`):

| Request | Response |
|---|---|
| `GET /` | The list of the policies. With a directory, it can make a new bundle. |
| `POST /policies` | Datastar: make a new bundle with the name in the signal `newBundle`. The response replaces the element `bundles`. |
| `GET /policies/{name}` | The page of a policy: its files, its examples and the first example. |
| `POST /policies/{name}/examples/{example}` | Datastar: choose an example. The response replaces the element `example`. |
| `POST /policies/{name}/files/{path}` | Datastar: show the file with the path in the code view. The response replaces the element `files`. |
| `GET /decisions?bundle={name}&example={example}` | A redirect to the page of the decisions of the bundle and the example. Without parameters, it opens the first bundle with its first example. The link **Decisions** of the navigation and the list **Bundle** of the page of the decisions open it. |
| `GET /signed-decisions?bundle={name}&example={example}` | The same for the page of the signed decisions. The home page of rego4k.dev links to it. |
| `GET /policies/{name}/decisions?example={example}` | The page of the decisions, with the input of the example. The link **Ask the decision server** opens it. |
| `GET /policies/{name}/signed-decisions?example={example}` | The page of the signed decisions, with the input of the example. The choice **Signed** of the page of the decisions opens it. |
| `POST /policies/{name}/decisions` | Datastar: the decision of the input in the signals, from the decision server. If the input is not JSON, the page shows the error and does not call the server. |
| `POST /policies/{name}/signed-decisions` | Datastar: the signed decision of the input in the signals. With the keys of upstreams, it also gets the signed input in the signal `signedInput`. |
| `POST /policies/{name}/signed-decisions/verify` | Datastar: verify the envelope in the signal `envelope`. The response replaces the element `verification`. |
| `POST /policies/{name}/decisions/examples` | Datastar: save the input as the new example with the name in the signal `newExample`. The response replaces the element `decisions`. The page of the signed decisions has the same action below `signed-decisions`. |
| `POST /policies/{name}/decisions/examples/{example}` | Datastar: copy the example into the signal `input`. The page of the signed decisions has the same action below `signed-decisions`. |
| `POST /policies/{name}/api/texts/input` | Datastar: the errors of the input after a change, for the editor of the debugger (`textEditor`). |
| `/debugger/` | The debugger of `DebuggerModule`, inside the navigation of the demo (`PAGE_FRAME`), with `DemoCatalog` as its catalog. |
| `/shaking/?bundle={name}&entrypoint={decision}` | The tree shaking page of `TreeShaking` ([`rego4k-server-shaking`](../modules/server/shaking/README.md)), inside the same frame as the debugger (`PAGE_FRAME`). The link **Show tree shaking for the decision** of the page of a policy opens it, with the path of the decision as the entrypoint. |
| `GET /openapi` | The OpenAPI descriptions of the server and of the debugger (`ApiDocs` of [`rego4k-server-docs`](../modules/server/docs/README.md)), inside the navigation of the demo (`DOCS_FRAME`). The link **OpenAPI** of the navigation opens it. |
| Each other path | The decision server, for example `/v1/data/...`, `/bundles/{name}/v1/signed/data/...` and `/openapi.json`. |

The pages get the files of a bundle from `DemoCatalog`, the catalog that the debugger also uses. It reads the files
from the disk, and its `save` writes them. The page of a policy
shows the files with the parts of the debugger: its explorer and its code view, read-only, with the colours of Rego
and JSON. The example input and the decisions are coloured JSON. Each page writes `sources.css` of the debugger
(`sourceStyles`) before `demo.css`, so the demo has the colours of the debugger in a light and a dark theme. A link to the debugger
is `/debugger/?bundle=<name>&query=<query>&input=<input>`, so the debugger opens the same bundle with the same input.

The unsigned and the signed decisions have a page each, with the same code (`pages/decisions/`): a `DecisionKind` gives
the paths, and `SigningControls.kt` has the controls that only the signed decisions have.

The page of the decisions has the layout of the debugger: the class `ide` of `sources.css`. It fills the window below
the navigation, and each column scrolls in its own box. Its parts are the parts of the debugger: the explorer with the
examples, and the JSON editor (`textEditor`) of the input. The input is in the Datastar signal `input`, so the page has
no state on the server. The link to the debugger is a form with the field `input`, which has the signal `input`. Thus
the debugger opens with the input as it is on the page.

## The look

The demo has the look of https://rego4k.dev: the design system "Workshop" of
[`site/content/design-system`](../site/content/design-system/DESIGN.md). The demo has no copy of it. The task `demoFiles` copies
`tokens.css`, `assets/` and `fonts/` of the design system into `design-system/` of the files of the demo, and the demo
serves them at `/design-system/`. Each page loads the tokens, `fonts/fonts.css` (JetBrains Mono, self-hosted) and the CSS
of Fontshare for Cabinet Grotesk and Satoshi. The favicon is `assets/favicon.svg`. The navigation has the mark of
the same file, inline, so that the tokens give its colours. The URL of Fontshare is in `Layout.kt` of the demo and of
the site, because the demo does not depend on the module of the site.

`demo.css` uses only the tokens. It also gives the debugger, the tree shaking page and the page of the decisions the
look of the site. The stylesheets of the debugger take each colour and font from a custom property, for example
`--panel` and `--mono` (see `sources.css` of [`rego4k-server-debugger`](../modules/server/debugger/README.md)).
`demo.css` sets each property to a token on the `body`. Code is on the green block (`--color-block`): the code view,
the editors and each `pre`. On the block, the keywords and the strings have the colours of the code of the site, and
the current line is `--color-block-line`. `DESIGN.md` gives the contrast of each colour. The debugger keeps its own
look when it runs alone or in another host, because only the demo loads `demo.css`.

The demo authenticates nobody. Each signed decision names the principal `{"issuer": "rego4k-demo", "subject": "visitor"}`.
The signing key in `src/main/kotlin/rego4k/demo/keys` is the test key of `rego4k-signing-verifier`. It is not a secret.
Its root certificate is `root.pem` of the tests of `rego4k-signing-verifier`.

## Tests

`DemoTest` drives the pages with `DatastarWebDriver` of http4k: the list of the policies, the page of a policy, a click
on an example, and the debugger with an example (it steps to the result). On the page of the decisions, it examines
the examples, the decision and the signed decision, an edited input, an input that is not JSON, the decision of the
policy with `http.send`, which the server does not sign, and the link to the debugger with the edited input. It also opens the page of the OpenAPI
descriptions from the navigation, and the tree shaking page from the page of each policy. For the bundle `orders`, it
checks the removed files and the deleted lines. It opens the tree shaking page from the navigation, checks the dry run
of the bundle `platform` for its two first entrypoints and the kept rules of `lib/roles.rego`, removes an entrypoint,
and then shakes it for other entrypoints. `BrowserTest` adds an entrypoint with Enter in a real browser.

`DecisionKindTest` opens the page of the unsigned and the page of the signed decisions, and moves between them with a
bundle and an example. `PhoneTest` does the same on a phone.

`DirectoryDemoTest` drives the demo on a temporary directory with `DatastarWebDriver`: an edit in the debugger that it
saves, a file that another editor changed before the save, a `bundle.tar.gz` that is read-only, a new bundle, a name
that is not safe, and an input that the page of the decisions saves as an example. `DemoCatalogTest` tests where a
save writes each file, the refusals (a changed file, a path that leaves the bundle, a YAML data file, a read-only
bundle), the reload of the server and the watch. `BundleDirectoryTest` and `InsidePathsTest` test each rule of the
layout and each path that can escape the directory. `OptionsTest` tests the command line, with the keys of upstreams.
`SignedInputTest` opens the page of the signed decisions of a demo with the key of an upstream: an empty field, a signed
input that the signed decision holds, and an envelope that is not valid.

`DemoTest` also checks that each page loads the tokens and the fonts of the design system, and nothing from another
host except Fontshare, and that the demo serves the same files as `site/content/design-system`. `BrowserTest` loads each page in
the headless browser of the debugger at 390 and 1440 px, in both themes: no page scrolls sideways, and no element goes
past the right edge. `./gradlew :demo:shots` also saves a screenshot of each page to `.scratch/demo-shots/`. Look at
them after a change of the styles.

`DemoBundlesTest` runs the Rego tests of the bundles as JUnit tests, with [`rego4k-testing-junit`](../modules/testing/junit/README.md).

## The screenshots of the website

The task `screenshots` takes the screenshots of https://rego4k.dev from the demo, on each build of the site, so they
show the debugger as it is. It starts the demo on a free port, and drives the debugger with Playwright and Chromium
(`screenshots/Screenshots.kt` in the tests): it opens the bundle `orders` with the order over the limit, starts, sets a
breakpoint on line 12 of `approval.rego`, and continues to it. It saves `debugger-light.png` and `debugger-dark.png` (the light and the dark colour scheme) to `build/screenshots`, and the
site gets the directory from the configuration `screenshots`.

```sh
./gradlew :demo:installChromium      # the Chromium of Playwright, with the packages that it needs
./gradlew :demo:screenshots          # takes the screenshots, or prints why it cannot
```

Without Chromium, the task prints why and takes no screenshot, unless `-PrequireScreenshots` requires them. The
workflow `site` installs Chromium and requires them. In the devcontainer, the firewall blocks the hosts of the browsers
of Playwright, and the driver of Playwright also needs `libatomic.so.1`. Thus the task takes no screenshot there. The
JavaFX `BrowserTest` stays, because it runs in `check` in each environment.
