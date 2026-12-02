# rego4k-server-debugger

`rego4k-server-debugger` is a policy debugger in the browser. It steps through the Rego while the evaluator of rego4k evaluates
it. At each step, it shows the step in the source, the bindings, the part of the input that the step reads, and the
output document as the rules make it.

![The debugger at a breakpoint on line 12. The Input panel shows the part of the input that `item.price` reads.](screenshot.png)

## Start it

```sh
./gradlew :server-debugger:run                 # http://localhost:8181
./gradlew :server-debugger:run -Pport=9000     # another port
./gradlew :server-debugger:runExample          # a free port, and open the example in the default browser
```

To start the example from an IDE, run `main` in `src/testFixtures/kotlin/rego4k/debugger/examples/ExampleDebugger.kt`.
The page opens with a policy, a data file and an input. Press
Ctrl+Enter to start, then F11 to step into the first expression.

The server has the builtins of OPA: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.

The Datastar client and the stylesheet are next to the Kotlin code that reads them, in `src/main/kotlin/rego4k/debugger`.
The module has no `resources` source set. The task `pageFiles` copies them to an output directory of the main source
set, so that the classes, the jar and the tests have them. The server reads them from the classpath, so it works in
any working directory.

To put the debugger in an application, give it a `Rego` with a `RegoCache`:

```kotlin
val rego = Rego(Builtins.stdlib + Builtins.provided, cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 256))
Debugger(rego).asServer(SunHttp(8181)).start()
```

Make one `Rego` when the application starts, and use it for all the requests. Each step compiles the modules again, and
the cache makes a compile of the same modules free.

The page sends each action to a path relative to its own URL, for example `api/edit`. Thus an application can serve
the debugger below a path, for example `/debugger/`. It removes the path from each request, and gives the rest to
`Debugger`. The URL of the page must end with `/`. `Debugger.page(Signals.of(files, query, input))` is the
page with the files (the modules and the data files), the query and the input of the application. This module does
this for the decision server (see [On the decision server](#on-the-decision-server)).

## On the decision server

`DebuggerModule.module(bundles, path)` is the module `debugger` of the decision server of
[`rego4k-server-core`](../core/README.md): the debugger below a path. The operator chooses it: a server without this
module has no debugger.

```kotlin
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) }, mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }))
DecisionServer(authentication, listOf(OpaApi.module(bundles), DebuggerModule.module(bundles, "/debugger"))).asServer(SunHttp(8181)).start()
```

- `GET /debugger/` is the page of the debugger with its example and the catalog of the bundles of the server: the
  name, the revision and the hash of each bundle. A click on a bundle opens it. `GET /debugger` redirects to the page,
  because the page sends each action to a path relative to its own URL.
- `GET /debugger/?bundle=billing&query=x%20%3A%3D%20data.billing.allow&input=%7B%22amount%22%3A%205%7D` is the page
  with the files of the bundle `billing` of the server, the query `x := data.billing.allow` and the input
  `{"amount": 5}`. Without a query, the query is the package of the first module. Without an input, the input is the
  first example input of the bundle. A bundle that the server does not have gives 404.
- The other requests go to the other modules of the server.

The files of a bundle are its modules, its data files and its example inputs. A YAML data file shows as JSON, at the
same path. The page offers these example inputs, in this order:
1. The inputs of the test rules: each `with input as {...}` in a rule whose name starts with `test_`, if its value is a
   constant. The example has the name of the rule.
2. The example files of the bundle: `examples/<name>.input.json` in any directory, for example
   `billing/examples/large.input.json`. This is a convention of rego4k. OPA ignores these files. `Bundle.exampleInputs`
   holds them.
3. The input that the user writes. A click on an example copies it into the editor of the input.

The debugger uses the `Rego` of the hosted bundles, with its `RegoCache`. The authentication filter of the server examines each
request to the debugger too. The debugger keeps no state, so it works with many instances of the server. The debugger
reads its Datastar client and its stylesheet from the classpath, so it works in any working directory.

`ServerCatalog` is the `BundleCatalog` of the hosted bundles: the name, the revision, the hash and the files of each
bundle.

## The screen

The header has the query and the buttons. Below it, a status line shows the current step, for example
`Paused at step 23: Enter expr policy.rego:7 role in data.admins`.

The page shows the files as an IDE does. The files are the modules and the data files, as in a bundle:
- The explorer on the left is a tree of folders. A module is in the folder of its package: `package billing.rules`
  is in `billing/rules`. A data file is a file with the name `data.json`. It is in the folder of its directory, which
  is its path in the data document, as in a bundle. A click on a folder closes or opens it. A click on a file focuses it.
- Before a replay, the focused file is a text editor, with a field for its path. The `+ Module` button adds a module,
  and the `− Remove` button removes the focused file. Below the file is the editor of the input, as JSON text. The
  editors and the query show the Rego and the JSON in colours, and mark the parse errors with a red wavy line. The
  messages of the errors are below the editor (see "The editors" below).
- In a replay, the focused file shows as code with line numbers, in the colours of the editors. Each step focuses the
  file of the step, and opens its folder. The line of the step has a yellow background, and a box marks the source
  text of the step. A click on a line number sets or removes a breakpoint, which shows as a red dot.
- In a replay, the explorer has the query as its first row. The steps of the query show there, as the steps of a rule
  show in its module. A breakpoint can be on a line of the query too.
- At an `Index` step, the lines of the rules that the rule index skips are gray and struck through, with the note
  "skipped by the rule index".

An application can give the debugger a catalog of its bundles (`BundleCatalog`), for example the bundles of a
decision server (see [On the decision server](#on-the-decision-server)). Then the explorer shows the bundles
above the files: the name, the revision and the hash of each bundle. A click on a bundle opens its files. The query
becomes the package of the first module, and the input becomes the first example input.

The debugger shows each JSON document in the pretty form of `JsonWriter`, with an indent of 2 spaces: the input,
the data files and the example inputs. It formats a document when it puts the document in an editor (a new page, a
bundle, an example input) and when a replay starts. It never formats while the user writes, so the caret does not
move. The **Format** button formats the input and the file of the editor, if they parse.

The example inputs show as buttons above the editor of the input. A click copies an example into the input. The
examples come from the files, in this order:
1. The inputs of the test rules: each `with input as {...}` in a rule whose name starts with `test_`, if its value is a
   constant. The example has the name of the rule.
2. The example files: `examples/<name>.input.json` in any directory, for example `billing/examples/large.input.json`.
   This is a convention of rego4k. OPA ignores these files in a bundle.

While the page edits, it shows only the explorer and the editors, and the editors use all the space. The panels
below show only in a replay. The **Edit** button hides them again.

In a replay, the right half has these panels:
- **Step**: the current event of the trace, for example `Read input.user.roles = ["dev", "admin"]`.
- **Bindings**: the vars of the body of the step and their values, with their names in the source. The compiler
  renames a var of a nested body, for example `x` to `x$2`, and the title of the row shows that name. The compiler
  also makes vars of its own, for example `$local3` for a term that it moves. They have no name in the source, so they
  show only after a click on **Show N vars of the compiler**.
- **Input**: the input document as a JSON tree. The part that the last read examined has a blue background, for
  example the array `input.user.roles`. The title shows the read. For a read of a local var, it also shows the part of
  the input, for example `u["admin"] = input["users"][1]["admin"]`. For a value that the policy made, see "Values that
  the policy makes" below.
- **Output document**: the values that the rules gave until now, at their paths in the data document. The last value
  has a green background. A `contains` rule makes a set, which shows as an array.
- **Data**: the base data, with the last read into `data` in blue.
- **Result**: the result of the query at the end.
- **Trace**: the last 500 steps, with a `| ` for each level of depth, as OPA's `--explain full` writes them. A click on
  a line shows its step.

The keys are the keys of the debuggers of IDEs: F11 steps into, F10 steps over, Shift+F11 steps out, and F8
continues. Ctrl+Enter starts a replay. Each key has a button with the same action.

## Steps

A step is one event of the tracer of core (`rego4k.evaluator.tracers`):
- A port of a node: `Enter`, `Exit`, `Redo` and `Fail`, as in OPA's trace and in the box model of a Prolog debugger.
  As in OPA, only a node with no solution has a `Fail`. The nodes are the query, the bodies of rules and functions, expressions, `not`, `with`, the body of `every` for each
  element, and the bodies of comprehensions.
- `Unify`: a unification (`=` or `:=`) and the vars that it binds.
- `Read`: a ref reads a value of `input` or `data`, with the exact path of the value.
- `Value` and `Member`: the rules give a value or a member of a set to the output document.
- `Index`: OPA's rule index selects the rules that the evaluator evaluates, for example
  `Index data.app.allow: evaluates 1 of 2 rules, skips policy.rego:4`. The index skips a rule whose conditions on the
  input, the base data or the args of a function cannot hold.
- `Error`: the error that stops the evaluation.

The commands:
- **Debug** starts a replay, and pauses at the first step.
- **Step back** pauses at the step before the current step.
- **Step into** pauses at the next step.
- **Step over** pauses at the next step that is not inside the current node. On the `Enter` of an expression, it pauses
  at the `Exit` or the `Fail` of the expression.
- **Step out** pauses at the next step outside the node that holds the current step.
- **Continue** pauses at the next breakpoint. A breakpoint pauses at the `Enter` of a node on its line.

Step over, step out and continue also pause at a breakpoint, and after 100000 steps, so that one request cannot run for
a long time. The **Edit** button ends the replay and goes back to the editors.

After the last solution of the query, the evaluation only searches for more solutions. A command does not pause there.
It goes to the end, for example `Done after 24 steps: 1 solution.`, and the page shows the result. The start records
the step of the last solution (`Recorded.lastSolution`). The trace keeps the steps of the search.

A click on a line of the trace shows its step: the step, the file and the line, the bindings, the reads and the output
document as they were at that step. The line of the current step has a yellow background. A replay goes back or forward
to any step (`POST /api/steps/{step}`).

## Design

### No state in the server

The server keeps no state between two requests. All the state of the page is in the Datastar signals of the page: the
files, the query, the input, the focused file, the closed folders, the breakpoints, the current step, and the recorded values of the replay
(`signals/Signals.kt`). Each action sends all the signals, and its response patches them. Thus any instance of the
server can answer any request, and a load balancer can send each request to another instance. The server scales
horizontally, with no sessions and no sticky routing.

### The replay

Rego is fast to evaluate, so each request evaluates the query again from the start (`replays/Replay.kt`). A tracer
counts the steps. It stops the evaluation at the step where the command pauses: the next step for step into, the step
before for step back, a step at a lower depth for step over and step out, and the next breakpoint after the current
step for continue. The evaluation does not run to its end. Then the server renders that step.

A replay to step N costs the evaluation of N steps. On a machine with a load of 3 (2026-12-02), one round trip
(compile, replay, render and the response) took these times. The example policy has an input with 800 items, and the
`jsonpatch` policy is the largest module set of the OPA conformance suite (3 modules, 784 lines):

| Step | Example, with the cache | Example, no cache | `jsonpatch`, with the cache | `jsonpatch`, no cache |
|---|---|---|---|---|
| 10 | 7.9 ms | 7.2 ms | 1.4 ms | 9.8 ms |
| 100 | 8.9 ms | 7.5 ms | 2.9 ms | 11.4 ms |
| 1000 | 7.6 ms | 7.9 ms | 8.2 ms | 15.3 ms |
| 10000 | 17.8 ms | 19.0 ms | 14.4 ms | 21.6 ms |

The `RegoCache` removes the compile: approximately 8 ms for `jsonpatch`. For the example, the render of the input (800
items, about 200 KB of HTML) costs more than the compile and the replay.

### Deterministic replays

Each replay must give the same steps. The start records the values that can change between two evaluations, and puts
them in the signal `recorded` (`replays/Recorded.kt`):
- The provided values: the time of the query, the local zone and the runtime of `Rego`. Each replay gives them to
  `Prepared.result` again. The start records the version of the time zone data too. The JVM gives the rules of the
  zones, so a replay cannot give them again. If another instance of the server has another version, the page shows a
  note: a step that reads a named zone can differ.
- The results of the impure builtins: `http.send`, `rand.intn`, `uuid.rfc4122`, `net.lookup_ip_addr`, and the
  `ES*` and `PS*` signatures of `io.jwt.encode_sign`. The start evaluates the query to its end one time, with no
  tracer. Core gives each impure call to an `ImpureCalls` of the query. The start records the result or the builtin
  error of each call, in the order of the calls. Each replay gives the recorded results again, and does not call the
  builtins. Thus `http.send` sends each request only one time, and two calls of `rand.intn` with the same args give the
  same number, as in one query of OPA.

The start records all three provided values, not only the ones that the query reads. This is simpler, and a value that
the query does not read has no effect.

### Datastar

The page uses [Datastar](https://data-star.dev) 1.0.5, and has no JavaScript of its own. The server renders all the
HTML. Each button and each line number has a `data-on:click` attribute with a `@post` action, and each editor has a
`data-bind` attribute. Each response is a stream of two Datastar events: `datastar-patch-signals` with all the signals,
and `datastar-patch-elements` with HTML. The keys are `data-on:keydown` attributes on the window.

If the page edits, or a replay starts or ends, the HTML is the element `debugger`, which holds all the page. In a
replay, a command patches only the parts of the page that it can change. Each part is in an element with the id
`part-<name>` (`Parts`). Each response patches the small parts: the toolbar, the status, the explorer, the step, the
bindings and the trace. The large parts (the code view, the input, the data, the output document, the result and the
catalog) have a key of their content in the signal `views` (`pages/Views.kt`). The response patches a large part only
if its key changes. The server compares nothing with an earlier response: the page sends the keys of what it shows.

For a step into from step 999 to step 1000 of the `jsonpatch` case of the conformance suite (3 modules, 784 lines,
2026-12-02, load 5 to 15), the response was 397 KB and took 15.2 ms (the median of 30) when it rendered all the page.
With the patches, it is 183 KB and takes 10.5 ms. The trace (500 lines, 136 KB) is now the largest part: each step
sends it again.

The server serves `datastar.js` (`server/datastar.js`, with its licence in `server/datastar-LICENSE.md`) from the module.
Thus the debugger works with no network, and the version of the client does not change. `DebuggerTest` examines the
SHA-256 of the file.

### The API

The routes of the actions are an http4k contract (`server/Debugger.kt`), with typed lenses for the signals, the path
parameters and the Datastar events (`server/Lenses.kt`). `GET /openapi.json` is the OpenAPI description. A body that is
not correct gets the status 400.

| Request | Action |
|---|---|
| `GET /` | The page, with the example in the signals |
| `GET /?bundle={name}&query={query}&input={input}` | The page with the files of a bundle of the catalog |
| `POST /api/commands/{command}` | `start`, `step_into`, `step_over`, `step_out`, `step_back`, `continue` or `show` |
| `POST /api/edit` | End the replay, and show the editors |
| `POST /api/focus/{index}` | Focus a file, or the query (`-1`) |
| `POST /api/folders/{index}` | Close or open a folder of the explorer |
| `POST /api/files/add` and `POST /api/files/remove` | Add a module, or remove the file of the editors |
| `POST /api/generated-vars` | Show or hide the vars of the compiler in the bindings |
| `POST /api/format` | Format the JSON documents of the editors, if they parse |
| `POST /api/steps/{step}` | Show a step of the replay, back or forward |
| `POST /api/bundles/{name}` | Open a bundle of the catalog |
| `POST /api/examples/{index}` | Copy an example input of the files into the input |
| `POST /api/breakpoints/{row}` | Set or remove a breakpoint on a line of the focused file |
| `POST /api/texts/{field}` | The parse errors of the text of an editor (`query`, `editor` or `input`), with their marks |

The body of each action is all the signals, as JSON. A module that does not compile, or an input or a data file that is not JSON, gives
a response with the error in the status line. The page then edits again.

The OpenAPI renderer needs an http4k JSON format. The debugger uses `http4k-format-kondor-json`.
[Kondor](https://github.com/uberto/kondor-json) is a small JSON library for Kotlin with no reflection. Jackson,
the usual format, has many modules and a long record of CVEs. The schema of a body in the description comes from the
JSON of its example.

### The editors

The editors of the files, the query and the input colour their text at each key, with no JavaScript library. Each
editor is a plain `textarea` over a `pre` with the coloured text (`components/Editors.kt`):
- The `textarea` and the `pre` have the same font, size, padding and line height. The text of the `textarea` is
  transparent, and its caret shows. Thus the browser does the editing, the selection, the undo, the paste and the
  input methods, and the user sees the coloured text below. A `data-on:scroll` attribute scrolls the `pre` with the
  `textarea`.
- The tokens of Rego come from the scanner of rego4k (`RegoTokens` in core): keywords, strings (also raw strings and
  the parts of template strings), numbers, comments, vars, operators and punctuation. A small scanner reads the tokens
  of JSON (`colours/JsonTokens.kt`). Each token is a `span` with a class, for example `tok-keyword`, and `debugger.css`
  gives the colours, light and dark.
- The server colours the text of the first page and of the code view of a replay (`colours/Colours.kt`).
- At each key, the browser colours the text. `components/colours.js` (about 200 lines of plain JavaScript, no build
  step) is a port of the two scanners. On each `input` event of an editor, it writes the `pre` again, at once. The
  `textarea` has the language of its text in `data-language`. The server serves the script next to `datastar.js`.
- The parser of rego4k gives the parse errors, with OPA's messages and positions. The span at the position of an error
  has the class `tok-error` and the message as its title. An error at the end of a line marks a space after the line.
- The browser cannot parse Rego with OPA's messages, so the server gives the errors. 200 ms after the last change of
  a text, `data-on:input__debounce.200ms` posts the signals to `POST /api/texts/{field}`. The response patches only
  the errors of that editor, not the colours and not the signals. Thus a response cannot change the text while the
  user writes. The errors element has the marks (`data-marks`) and the hash of the text that has them (`data-hash`, as
  Java's `String.hashCode`). The script shows the marks only on that text. The server keeps no state for this either.

In the WebKit of `BrowserTest` (JavaFX, the software renderer, 2026-12-02), a key in a module of 200 lines gave the
new colours after 11 ms to 12 ms (the median of 20 keys, the maximum 22 ms to 25 ms in two runs). Before, the colours came 200 ms after the last
key, plus the round trip.

`OpaColoursTest` runs `colours.js` in GraalJS, in the JVM of the test, on the 2672 distinct modules and queries of the
conformance suite and on the tricky texts of `ColoursTest`. Each text goes through both tokenizers. The tokens of the
browser are the tokens of the server: the same kinds and the same ranges, with no exception.

### The output document

The output document is the part of the data document that the rules made until the current step. The evaluator
evaluates a rule only when a ref reads it, so the document grows in the order of the evaluation. A value that a rule
gives inside a `with` modifier is not in it, because it comes from other documents.

## Components: your own look

The page is HTML from kotlinx.html components (`components/`). `DebuggerComponents` has one function for each part of
the page, and each part gets a typed model (`models/`). `DefaultComponents` is the look of the screenshot, with its
stylesheet. It is the default, so the debugger needs no configuration.

To give the debugger another look, give it other components. A subclass of `DefaultComponents` can change one part:

```kotlin
class PlainButtons : DefaultComponents() {
    override fun FlowContent.toolbar(toolbar: Toolbar) {
        textEditor(this@PlainButtons, toolbar.query)
        for (command in toolbar.buttons) {
            button(classes = "my-button") { id = command.id; disabled = !command.enabled; on(command.action); +command.label }
        }
    }
}

Debugger(rego, PlainButtons())
```

The components cannot break the protocol by mistake:
- The server makes the frame: the `head` with the Datastar client, the `body` with the signals, and the element with
  the id `debugger`, which each response replaces. The layout of the components is in that element.
- An element starts an action only with `on(action)`, and a field gets its value only with `bind(field)`. The models
  give the actions and the fields, and only the server makes an action. Thus each action has a route.
- The layout places the parts (`Parts`). Each part calls the function of its component with its model.
- An editor of Rego or JSON is a `textEditor(components, text)`. It makes the `textarea` and the elements that a
  change of the text patches. The components give only the coloured text (`colouredText`) and the errors
  (`textErrors`).

`ComponentsTest` steps through a policy with other components.

## Values that the policy makes

A policy can make a value from the input, for example with `object.union`, or it can replace the input with
`with input as`. Such a value is not a part of the input, so the Input panel cannot show the path of a read of it.
`DocumentIndex.examined` finds the part of the documents that the read examines:
- A read of `input` or `data` examines the value at its path, if that value is the value of the read. If a `with`
  modifier replaced the document, the policy made the value.
- A read of a local var examines the part of the documents that the value of the var is. The debugger finds it by the
  identity of the value. If the value is not a part of the documents, the policy made it.
- A part of a value that the policy made can be a part of the documents. `object.union` keeps the arrays and the
  objects of its operands. Then the read shows the first such part on its path.

The title of the Input panel tells which case it is:

| Read | Title | Highlight |
|---|---|---|
| `input.user.roles` | `input["user"]["roles"]` | `input.user.roles` |
| `u.admin`, with `u` from `input.users` | `u["admin"] = input["users"][1]["admin"]` | `input.users[1].admin` |
| `m.roles[0]`, with `m := object.union(input.user, {"x": 1})` | `m["roles"][0]: a value that the policy made, from input["user"]["roles"][0]` | `input.user.roles[0]` |
| `input.user` in `with input as {"user": {}}` | `input["user"]: a value that the policy made` | none |

## Limits

- The path of a read of a local var comes from the identity of the value of the var (`recordings/DocumentIndex.kt`).
  For example, after `some u in input.users`, the value of `u` is the same object as `input.users[1]`. Thus the read
  `u.admin` has the path `input.users[1].admin`.
- A scalar has no identity in the input. Thus a read of a scalar in a value that the policy made shows no part of the
  input, also if the scalar came from the input.
- The compiler moves some terms into expressions of their own, for example a nested call or the head of a
  comprehension. Such an expression has the location of its term, so the code view marks the term. A step of a rule or a
  function marks the first character of its line.
- The start records the results and the builtin errors of the impure calls. A call that stops the evaluation with
  another error, for example a bug in a builtin, has no record. A replay calls that builtin again.
- A recorded value goes through JSON. An impure builtin gives JSON values, so this changes no value.
- Each step of a replay sends the trace again: 500 lines. A patch that appends the new lines would be smaller.

## Tests

`DebuggerTest` tests the HTTP API with the server in memory: a request with the signals gives a response, the same
signals give the same response, also from a second instance of the server, each command replays to its step, the
editors, a module with an error, a body that is not correct, the OpenAPI description, and the SHA-256 of `datastar.js`.

`WorkingDirectoryTest` runs `main` in an empty directory, and gets the page with the stylesheet and `datastar.js`.

`ColoursTest` tests the colours of Rego and JSON: template strings with nested expressions and strings, raw strings,
comments, `#` in strings, numbers with exponents, strings with no end, and the marks of the errors.

`PageTest`, `ReplayTest` and `ComponentsTest` test the page in `DatastarWebDriver` (`http4k-testing-webdriver-datastar`):
a browser in memory that runs the Datastar attributes of the page and sends each action to the server in the same
process. They click the buttons and the line numbers, and examine the current line, the mark of the source text, the
bindings, the highlighted path in the input and the data, the output document, the result, the query, the rules
that the rule index skips, a value that the policy made, the explorer with two packages and a data file in a folder,
a catalog of bundles with the example inputs (`CatalogTest`),
the colours of the editors and of the code view, a parse error, and
a replay of a module that the editor changed. The driver runs no JavaScript, so a test of the page sees the new
colours after the next action. `DebuggerTest` posts to `/api/texts/{field}`, and `BrowserTest` examines the colours
at each key. `ReplayTest` steps through a policy with
`rand.intn` and an in-memory `http.send` (`rego4k-http4k`) to its end, back to the start, and to the end again. The
steps and the result are the same, and the handler of `http.send` gets one request.

The driver does not run JavaScript, so it cannot test the keys. `BrowserTest` loads the page from the real server in
a headless browser (`Browser`): the WebKit engine of JavaFX (`WebView`) on Monocle, the headless platform of JavaFX. It
examines only what the driver cannot: the page below a path (`/debugger/`) sends its actions to the paths below it,
WebKit loads the Datastar client as an ES module, Datastar reads the streamed
responses of `fetch`, the keys start the commands, and a change of a text patches its colours after the debounce. It also writes `build/screenshots/debugger.png`, the source of
`screenshot.png`. Gradle gets the jars of JavaFX for the platform of the machine from Maven Central.

`DebuggerModuleTest` runs the decision server with the debugger below `/debugger`. It tests the authentication, the
redirect, the page and `datastar.js`, a page with a bundle of the server, a replay of its query in `DatastarWebDriver`,
and the errors for a bundle.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- [`rego4k-server-core`](../core/README.md) (`api`), for `DebuggerModule`.
- For the tests only: [`rego4k-server-policies`](../policies/README.md), for a server with OPA's API next to the debugger.
- http4k-core (`org.http4k:http4k-core`, `api`), for the server (`SunHttp`, from the JDK) and the routes.
- kotlinx.html (`org.jetbrains.kotlinx:kotlinx-html-jvm`, `api`), for the components. It depends only on the Kotlin
  standard library.
- http4k-web-datastar (`org.http4k:http4k-web-datastar`), for the Datastar events. It brings `http4k-realtime-core`
  and `values4k`.
- http4k-api-openapi (`org.http4k:http4k-api-openapi`), for the contract and the OpenAPI description. It brings
  `http4k-api-jsonschema`, `http4k-format-core` and `http4k-security-core`.
- http4k-format-kondor-json (`org.http4k:http4k-format-kondor-json`), the JSON of the OpenAPI description. It brings
  `kondor-core` and `kondor-outcome`, which depend only on the Kotlin standard library.
- [`rego4k-builtins-stdlib-pure`](../../builtins/stdlib-pure/README.md), [`rego4k-builtins-stdlib-provided`](../../builtins/stdlib-provided/README.md), [`rego4k-builtins-stdlib-impure`](../../builtins/stdlib-impure/README.md) and [`rego4k-builtins-yaml`](../../builtins/yaml/README.md), for the builtins of the `main` function.
- For the tests only: GraalJS (`org.graalvm.polyglot:polyglot` and `js-community`) for `OpaColoursTest`,
  `snakeyaml-engine` to read the conformance suite, `http4k-testing-webdriver-datastar` (it brings Selenium's API, jsoup and Moshi),
  [`rego4k-http4k`](../../http4k/README.md) for an in-memory `http.send`, and JavaFX (`org.openjfx:javafx-web` and its
  modules, for the platform of the machine) with Monocle (`org.testfx:openjfx-monocle`), for the headless browser.
