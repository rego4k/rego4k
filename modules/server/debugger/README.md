# rego4k-server-debugger

`rego4k-server-debugger` is a debugger for Rego policies, in the browser. You write or open a policy, give it an input, and step through the
evaluation as you step through Kotlin in an IDE. At each step you see the line in the source, the bindings of the
vars, the part of the input that the step reads, and the output document as the rules make it.

![The debugger of the demo at a breakpoint on line 12 of `approval.rego`. The Input panel marks the part of the input that the line reads.](https://rego4k.dev/images/debugger-light.png)

The task `screenshots` of the [demo](../../../demo/README.md) takes this screenshot with Playwright on each build of the site.

## Try it

```sh
./gradlew :server-debugger:runExample          # a free port, and the example opens in your browser
./gradlew :server-debugger:run                 # http://localhost:8181
./gradlew :server-debugger:run -Pport=9000     # another port
```

The example has a policy with the rules `allow` and `deny`, a data file and an input. Press Ctrl+Enter to start. The
status line then says `Paused at step 5: Enter data.app.allow`: the debugger pauses at the first step in a policy, and
the steps before it are in the query. Press F11 a few times, and watch the locals fill in the section **Variables**. Click the line number of `item.price > 100` to set a breakpoint, and press F8.
The debugger runs to that line. Press F11 twice: the tree of the input opens at `items[0].price` and marks it in blue,
because that is the value that the line reads. Click **Step back** to go back one step. The keys are the keys of IDE debuggers: F11 steps into, F10 steps over,
Shift+F11 steps out and F8 continues. Each key also has a button.

To start the example from an IDE, run `main` in `src/testFixtures/kotlin/rego4k/debugger/examples/ExampleDebugger.kt`.
The standalone server has the builtins of OPA: `Builtins.stdlib(regex)`.

## Put it in your application

The debugger is an http4k `HttpHandler`. Give it a `Rego` with a `RegoCache`. Make one `Rego` when the application
starts, and use it for all requests. Each step compiles the modules again, and the cache makes that free.

```kotlin
val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 256))
Debugger(rego).asServer(SunHttp(8181)).start()
```

Most applications have more than Rego, and want the debugger on one of their own pages. Give the debugger three things:

- a `BundleCatalog`: your bundles, with their modules, data files and example inputs;
- a `PageFrame`: your page around the debugger, with your navigation, breadcrumbs and stylesheets;
- a path: `Mount` of [`rego4k-server-core`](../core/README.md) serves the debugger below any path that you choose.

This host application shows the debugger at `/admin/policies/debug/`, inside its own admin layout, behind its own login:

```kotlin
val catalog = object : BundleCatalog {
    override fun bundles() = listOf(CatalogBundle("billing", revision = "42", hash = "6c1f..."))
    override fun files(name: String) = if (name != "billing") null else listOf(
        SourceFile("billing/policy.rego", billingPolicy),
        SourceFile("billing/data.json", """{"limit": 100}"""),
        SourceFile("billing/examples/large.input.json", """{"amount": 500}"""),
    )
}

val frame = PageFrame { debugger ->
    head {
        title("Admin: policies")
        link(rel = "stylesheet", href = "/assets/admin.css")
        debugger.head(this)
    }
    body {
        nav { a("/admin") { +"Admin" }; a("/admin/policies") { +"Policies" } }
        ol("breadcrumbs") { li { a("/admin") { +"Admin" } }; li { +"Debug" } }
        main { debugger.content(this) }
    }
}

val debugger = Debugger(rego, catalog = catalog, frame = frame)
val application = routes(
    "/admin" bind GET to adminHome,
    adminLogin.then(Mount("/admin/policies/debug", debugger).route),
)
```

The frame must call `debugger.head` in the `head` and `debugger.content` in the `body`. The head adds the Datastar
client, the script that colours the editors, and the styles of the debugger. The content is one `div`. Each action of
the page patches only elements inside it, so your navigation and breadcrumbs never change. Without a frame, the
debugger uses `PageFrame.DEFAULT`, a page with only the debugger. `debugger.title` is the name of the page, `Debugger`,
for the `title` of your document. A `PageFrame` is not only for the debugger: other pages of the components can use the
same frame.

The debugger fills the height of its box, and the page itself does not scroll: each column of the debugger scrolls in
its own box, so the toolbar stays in view while you step. Give the element around `debugger.content` a height, for
example with a flex layout of your page. The stylesheet of the debugger sets `html, body { height: 100% }`, and limits
its other rules to the element `#debugger`, so it does not change your navigation.

In a window of at most 900 px, for example on a phone, the parts stack and the page scrolls. The element around the
content then needs no height. In a replay, the step buttons stay at the top of the window, and the status line stays at
the bottom. After **Debug**, the page scrolls to the code.

The stylesheets take each colour and font from a custom property of `sources.css`, for example `--bg`, `--panel`,
`--accent`, `--accent-text`, `--tok-keyword`, `--sans` and `--mono`. To give the debugger the look of your application,
set these properties on an element around the debugger, for example the `body`. Your values win over the defaults on
`:root`. The demo of rego4k maps them to the tokens of its design system (see `demo.css` of the demo).

The page uses only relative URLs: its actions, its scripts (`datastar.js` and the web components) and `openapi.json`. So it works below any
prefix. The URL of the page must end with `/`. `Mount` redirects `/admin/policies/debug` to `/admin/policies/debug/`.

`GET /admin/policies/debug/?bundle=billing&query=data.billing.allow` opens the bundle `billing` with that query. You can
also give the input as JSON text: `&input=%7B%22amount%22%3A%205%7D`. Without a query, the query is the first example
entrypoint of the bundle, or else the package of the first module. Without an input, the input is the first example input of the bundle. The page also shows the bundles
of the catalog in the explorer, and a click opens one.

`HostApplicationTest` does exactly this: it mounts the debugger below `/tools/policies/debug` in the routes of a host,
behind a filter of the host, with a navigation and breadcrumbs. It steps through a policy, and checks that the
navigation and the breadcrumbs stay.

### The parts of the debugger on your own pages

Your pages can also show the files of a bundle as the debugger shows them, without the debugger. The demo
([`demo`](../../../demo/README.md)) does this on the page of each policy and on the page of its decisions. Use these parts:

- `explorerRows` and `codeView` (package `pages`) make the models of the explorer and the code view from a list of
  `SourceFile`s. Give the actions of your own routes, with `Action(path)`. A null action makes a part read-only: a
  folder that stays open, or a line with no breakpoint.
- `DefaultComponents().explorer` and `DefaultComponents().code` write the HTML of the models.
- `spans` writes coloured text, for example the spans of `jsonSpans` (package `colours`) in a `pre`.
- `textEditor` writes an editor of Rego or JSON, for example the input of `Colours.json`: the web component
  `<rego-editor>` (see "The web components" below). The editor posts the text to the path `api/texts/<signal>`,
  relative to the page. Give a route at that path that writes the `errors` of the text. The page needs the scripts
  `datastar.js` and `rego-editor.js` of the debugger.
- `on` and `bind` give an element an action of your own routes and a signal.
- `sourceStyles` writes `sources.css` in the `head`: the colours of the light and the dark theme, the classes of the
  tokens, the explorer, the code view and the editors. An element with the class `ide` is the layout of the debugger:
  a grid of columns that fills its box, and each column scrolls in its own box. A narrow window stacks the columns, and the page scrolls.
  The debugger writes `debugger.css` after it.

### The web components

The pages have no JavaScript outside a web component of [Rocket](https://data-star.dev/reference/rocket), the
components of Datastar. The server writes the element of each component and its children with kotlinx.html. The script
of the component (package `scripts`, see `Script`) defines its tag in the browser. Each component imports
`./datastar.js`. Thus a module serves the scripts of its components next to `datastar.js`, and each page loads one
Datastar.

| Tag | Script | Attributes | Signals | Kotlin |
|---|---|---|---|---|
| `<rego-editor>` | `rego-editor.js` | `language`: `rego`, `json` or `text`. `errors`: the id of the element with the parse errors. | The `textarea` binds the signal of its field, for example `editor`. | `textEditor` |
| `<request-failure>` | `request-failure.js` | None. The server writes the messages. | None. | `requestFailure` |
| `<scroll-into-view>` | `scroll-into-view.js` | `page`: scroll the page, not the box around the parent. The element is hidden. | None. | `scrollIntoView`, `scrollPageIntoView` |
| `<theme-switch>` | `theme-switch.js` | None. The host writes its buttons. | The action `@choose(choice)`, and the local signals `$$choice` (`light`, `dark` or `system`) and `$$dark`. | `Themes` |

To use a component on a page of your application, do these steps:

1. Write its element with the Kotlin function of the table. `webComponent(tag) { ... }` writes the element of any
   component.
2. Load `datastar.js` and the script of the component as modules in the `head` of the page.
3. Serve the scripts with `Script.route` at the same path, or load them from the path of the debugger.

The page of the debugger and the tree shaking page load and serve each script of `Script`, so a `PageFrame` can use
each component. `<theme-switch>` sets the attribute `data-theme` on `<html>`, which the tokens follow. Before the first
paint, the inline script `Themes.FIRST_PAINT` sets the theme of the stored choice: write it with `firstPaint()` at the
start of the `head`. It is the only script outside a component. If your Content-Security-Policy allows no inline
script, add `Themes.FIRST_PAINT_SOURCE` (its SHA-256) to `script-src`, as the demo does.

### Example inputs

The editor of the code and the pane of the examples are side by side. The pane lists the example inputs above the
editor of the input. A click copies an example into the input, and the list marks the example of the input. The examples come
from the files. First come the inputs of the test rules: each constant `with input as {...}` in a rule whose name
starts with `test_`, with the name of the rule. Then come the example files `examples/<name>.input.json`, in any
directory. This file convention is rego4k's. OPA ignores these files in a bundle, and `Bundle.exampleInputs` keeps them.

An example file can have a description in Markdown: the file `examples/<name>.md` next to `examples/<name>.input.json`
(`Bundle.exampleDescriptions`, see [`rego4k-bundles-core`](../../bundles/core/README.md)). When the input is the
example, the pane shows its description below the list. The description is CommonMark, and the page escapes the HTML
in it.

The explorer has no row for the description of an example input. When the editor shows the example input, the
description shows above it, so the user reads the two at the same time. **Edit the description** opens the Markdown in
the editor, and **Done** shows the example input again. If the example has no description, **Add a description** adds
an empty `examples/<name>.md`. A save writes the description with the other files. A rename of an example input
renames its description, and a delete deletes it. A description with no example input has its own row.

### On the decision server

The decision server of [`modules/server`](../README.md) has a module for the debugger. `DebuggerModule.module(bundles)`
puts the debugger below `/debugger`, with the hosted bundles as its catalog (`ServerCatalog`). The debugger then uses
the `Rego` of the server, and the authentication filter of the server checks each request to the debugger too.

```kotlin
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) }, mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }))
DecisionServer(authentication, listOf(OpaApi.module(bundles), DebuggerModule.module(bundles))).asServer(SunHttp(8181)).start()
```

A YAML data file of a bundle shows as JSON at the same path. A bundle that the server does not have gives 404.
To put the debugger in the navigation of your application, give the module a frame:
`DebuggerModule.module(bundles, "/debugger", frame)`. The [demo](../../../demo/README.md) does this.
To give the debugger another catalog than the hosted bundles, give the parameter `catalog`.

### Save the files

A `WritableCatalog` is a catalog that can write the files of its bundles, for example the files of a directory. While
the page edits a bundle of such a catalog, the explorer has the button **Save** (Ctrl+S). The page keeps the
`SourceFile.hash` of each file when it opens the bundle. Save gives the files whose hash is not the same now to
`WritableCatalog.save`, each as a `FileChange.Write` with the hash that the page read. The hash is of the text in the
form of the page, so a JSON document that only has another format is not a change. For each file that the page read
and that the user deleted or renamed, Save gives a `FileChange.Delete`.

The catalog writes the files and gives the message for the status line, for example `Saved policy.rego.` If another
editor changed a file since the page read it, the catalog writes no file and throws a `SaveException`. The status line
then shows its message, and the page keeps the changes. If `readOnly(name)` gives a reason, the page shows the reason
in the explorer and has no Save. The [demo](../../../demo/README.md) saves the files of a directory of bundles.

### Add, rename and delete files

While the page edits, the tab **Files** has a field with the path of the open file, and the buttons **New**,
**Rename** and **Delete**:

- **New** adds a file at the path of the field, and opens it. A module gets a package from its directory, so
  `lib/new.rego` starts as `package lib`. A data file and an example input start as `{}`.
- **Rename** gives the open file the path of the field. The path can be in another directory. The breakpoints of the
  file move with it.
- **Delete** deletes the open file and its breakpoints, and opens the next file. The page keeps one file at least, so
  the only file has no **Delete**.

The page checks the path first (`pathError`). A path must not be empty, and it must not start with `/`. No name in
it can be empty, `.` or `..`. The file must be a module (`.rego`), a data file (`data.json`) or an example input
(`examples/<name>.input.json`), and no other file can have the path. If the path is not correct, the status line
tells why, and the page keeps the files and the path.

These changes are in the signals of the page, as the edits of a file are, so the server keeps no state. Save writes
each new or renamed file, and deletes the old path of each renamed or deleted file. Only a bundle of a
`WritableCatalog` that is not read-only has **Save** (`canSave`). On each other bundle, and on a page with no bundle,
the user can still add, rename and delete files to debug a change, but the changes stay on the page.

### Your own look

The colours, the fonts and the radii of the pages are design tokens: the custom properties of `tokens.css` in
`rego4k-server-core` (`Tokens`), with a light and a dark theme. Give the pages your own stylesheet after them, and
change any token there. The pages load it after the default tokens:

```kotlin
// /brand/tokens.css: :root { --accent: #7b1fa2; --mono: "JetBrains Mono", monospace; --radius: 2px; }
DebuggerModule.module(bundles, tokens = Tokens(listOf("/brand/tokens.css")))
Debugger(rego, DefaultComponents(Tokens(listOf("/brand/tokens.css"))))
```

The dark theme applies when the system prefers it and `<html>` has no `data-theme="light"`, or when `<html>` has
`data-theme="dark"`. `StylesheetTest` checks that `sources.css` and `debugger.css` take each colour, font and radius
from a token. The section "Your own look" of `site/content/pages/docs/debugger.md` lists each token.

`PageFrame` changes the page around the debugger. `DebuggerComponents` changes the debugger itself. It has one
kotlinx.html function for each part of the page, and each part gets a typed model. `DefaultComponents` is the look of
the screenshot. A subclass can change one part:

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

The components cannot break the protocol of the page by mistake. An element starts an action only with
`on(action)`, and an input field gets its value only with `bind(field)`. The models give the actions and the fields,
so each action has a route on the server. A part that the user opens and closes, for example a section, a tab or a
node of a tree, has a `Toggle` of a model. Give it to elements with `toggle(toggle)`, `choose(toggle, open)`,
`shownWhen(toggle)` and `classWhen(cssClass, toggle)`. The browser keeps the state of each toggle in the signal `open`,
with no request. The page sends the signal with each action, so a response keeps what the user opened. An editor of Rego or JSON is a `textEditor(components, text)`, which makes
the elements that a change of the text patches. `ComponentsTest` steps through a policy with other components.

## What you see

The page is laid out as an IDE, as the debugger of Regal in VS Code. The panel on the left has two tabs if the
debugger has a catalog: **Bundles** opens a bundle, and **Files** shows the files of the page. A bundle opens in the
tab **Files**, which shows the name of the bundle above its tree. The button with the arrow closes the panel, and the source then gets its width. The explorer in the
tab **Files** is a tree of folders. A module is in the folder of its
package, so `package billing.rules` is in `billing/rules`. A data file is a `data.json` in the folder of its path in
the data document, as in a bundle. Click a file to edit it. The path of the file shows as a breadcrumb above the editor, for example `lib / roles.rego`. The field above the tree adds, renames and deletes files
(see "Add, rename and delete files"). The editors colour Rego and JSON as you type, and mark parse errors with a red wavy line, with OPA's message below the editor. The **Format** button indents the JSON
documents.

Press **Debug**, before the query, and the page starts a replay. The arrow after the query opens a list of
entrypoints: first the example entrypoints of the bundle (`CatalogBundle.entrypoints`, from `entrypoints` in the
`metadata` of the `.manifest`, see [`rego4k-bundles-core`](../../bundles/core/README.md)), then the package of each
module. A click makes the entrypoint the query. When the page opens a bundle, the query is its first example
entrypoint. The bar above the code has the query and the step buttons. Each button
is an icon, with its name and its key in its title. The focused file becomes code with line numbers. The line of the current
step has a yellow background, and a box marks the source text of the step. Each step opens the file of the step.
Click a line number to set or remove a breakpoint. The query is the first row of the explorer, and you can step
through it and set breakpoints on it too. At an `Index` step, the rules that OPA's rule index skips are grey and
struck through.

The sections on the right show the state at the current step. A click on the title of a section closes it or opens it.

- **Variables**: trees of JSON. Each row shows a value on one line, and a click on a collection shows its members.
  - **Locals**: the vars of the current body, with their names in the source. The compiler renames a var of a nested
    body, for example `x` to `x$2`, and the row shows that name in its title. **Show N vars of the compiler** also
    shows the vars that the compiler makes, for example `$local3`.
  - **Input** and **Data**: the documents. The part that the last read examined has a blue background. A step that
    reads a document opens the tree at the part that it reads. The key of each part that the whole query reads is underlined, so the
    unread parts show which fields the policy does not need. The debugger finds them with one more evaluation, with a
    lazy input and no tracer (`Recorded.reads`).
  - **Output document**: the values that the rules gave so far, at their paths in `data`. The last value is green.
  - **Result**: the result at the end.
- **Call stack**: the last 500 steps of the trace, the newest first. Each row has the number of the step, the
  operation (`Enter`, `Eval`, `Unify`, `Read`, `Redo`, `Exit`, `Fail` and so on), the expression, indented by its
  depth, and the file and the line. Its title shows the event of the current step. Click a row to go to its step.
- **Breakpoints**: each breakpoint with its file and line. Click one to show its file, and click × to remove it.

The page has no watch of expressions.

### Tools

Below the editors, the bar **Tools** has a button for each tool of the debugger. A tool runs on the files, the query
and the input of the page, and its output shows below the bar. A tool runs while the page edits, so a click in a
replay ends the replay. The tools by default are `OPA_TOOLS` (package `rego4k.debugger.tools.opa`):
- **Format** formats the module in the editor as `opa fmt` does (`Formatter` of `rego4k-formatter`), and puts the
  result in the editor. The page keeps the text in its signals, so **Save** writes it. It also formats the JSON
  documents, as the button **Format** of the input does.
- **Test** runs the tests of the modules, as `opa test` does (`TestRunner` of `rego4k-testing-core`), with the data
  files as the data. Each test shows its outcome (`PASS`, `FAIL`, `ERROR` or `SKIPPED`), its name, its file and line,
  and its error or the output of `print`.
- **Parse** shows the AST of the module in the editor as OPA's AST JSON, as `opa parse --format json` writes it
  (`AstJson` and `AstJsonText` of core). For a data file, it tells to open a module.
- **Explain** evaluates the query with the input and the data files, and shows the explanation of
  `opa eval --explain full --format pretty` (`Explanation.FULL` of core): the location and the event of each step.
- **Partial** evaluates the query partially with the input unknown, as `opa eval --partial --unknowns input` does
  (`Rego.Policy.partial`). It shows the residual queries and the support modules as OPA's AST JSON, in the object
  `partial` of `opa eval --format json`.

A tool is a `DebuggerTool`: a name, a label, a title and a function from the `Rego` and the signals to the new signals
and a `ToolOutput`. `Debugger(rego, tools = ...)` and `DebuggerModule.module(..., tools = ...)` take the list, so a
host application can leave out a tool, decorate it, or add its own. Each tool has the route `POST api/tools/{name}`.
`ToolsTest` clicks each tool in `DatastarWebDriver`.

The browser opens and closes the sections, the trees, the tabs and the panel on the left with no request. A step
keeps them as you left them.

**Step over** pauses at the next step of the current query or of a query that holds it. Thus it runs the rules of
an expression without a pause. **Step out** pauses at the `Exit` of the current query, or at the first step outside it.
**Continue** pauses at the next breakpoint. These commands also stop after 100000 steps, so one request cannot run for a long time. After the
last solution of the query, the evaluation only searches for more solutions, so a command does not pause there. It
goes to the end, for example `Done after 24 steps: 1 solution.`, and shows the result. **Edit** ends the replay.

A step is an event of the tracer of core (`rego4k.evaluator.tracers`): the `Enter`, `Exit`, `Redo` and `Fail` of a
node, as in OPA's trace; a `Unify`; a `Read` of `input` or `data`, with the exact path; a `Value` or `Member` that a
rule gives; an `Index` of the rule index; and an `Error`.

### Values that the policy makes

A policy can build a value from the input, for example with `object.union`, or replace the input with
`with input as`. Such a value is not a part of the input, so the debugger looks for the part of the documents that the
read examines (`DocumentIndex.examined`). It follows the identity of the values: after `some u in input.users`, the
value of `u` is the same object as `input.users[1]`, so the read `u.admin` marks `input.users[1].admin`. The title of
the Input panel tells you which case applies:

| Read | Title | Marked |
|---|---|---|
| `input.user.roles` | `input["user"]["roles"]` | `input.user.roles` |
| `u.admin`, with `u` from `input.users` | `u["admin"] = input["users"][1]["admin"]` | `input.users[1].admin` |
| `m.roles[0]`, with `m := object.union(input.user, {"x": 1})` | `m["roles"][0]: a value that the policy made, from input["user"]["roles"][0]` | `input.user.roles[0]` |
| `input.user` in `with input as {"user": {}}` | `input["user"]: a value that the policy made` | nothing |

A scalar has no identity, so a read of a scalar in a value that the policy made marks nothing, even if the scalar
came from the input.

## How it works

The server keeps no state. All the state of the page is in its Datastar signals (`signals/Signals.kt`): the files,
the query, the input, the breakpoints, the current step and the recorded values of the replay. Each action sends all
the signals, and its response patches them. So any instance of the server can answer any request, with no sessions
and no sticky routing.

Rego is fast, so each request evaluates the query again from the start (`replays/Replay.kt`). A tracer counts the
steps, and stops the evaluation at the step where the command pauses. A replay to step 10000 of the largest module set
of the conformance suite (`jsonpatch`, 3 modules, 784 lines) took 14 ms with the cache (2026-12-02, load 3). A step
into from step 999 patches only the parts of the page that change: the response was 183 KB and took 10.5 ms. The large
parts (the code view, the documents, the result and the catalog) have a key in the signal `views`, and the response
patches such a part only if its key changes.

Each replay must give the same steps. So the start records what can change between two evaluations, in the signal
`recorded` (`replays/Recorded.kt`): the time of the query, the local zone, the runtime, the version of the time zone
data, and the result or the error of each impure call (`http.send`, `rand.intn`, `uuid.rfc4122`, and others). Each
replay gives these values again, through `ImpureCalls` of core. So `http.send` sends each request only one time, and
`rand.intn` gives the same number at each step. If another instance of the server has other time zone data, the page
shows a note.

The page uses [Datastar](https://data-star.dev) 1.0.5, in the bundle with Rocket (its web components). The server renders all the HTML with kotlinx.html. Each button
has a `data-on:click` attribute with a `@post` action, and each response is a stream of Datastar events. The server
serves `datastar.js` (with its licence in `scripts/datastar-LICENSE.md`) itself, so the debugger needs no network.
`DebuggerTest` checks its SHA-256.

Each editor is a `textarea` with transparent text over a `pre` with the coloured text (`components/Editors.kt`). The
browser does the editing, the selection and the undo. At each key, the web component `<rego-editor>`
(`scripts/rego-editor.js`, with a port of the scanners of the server) colours the text again. 200 ms after the last
key, the page gets the parse errors from the server, with OPA's messages. `OpaColoursTest` runs the scanners of
`rego-editor.js` in GraalJS on the 2672 modules and queries of the conformance suite: the browser and the server give
the same tokens for each text.

The actions are an http4k contract with typed lenses (`server/Debugger.kt` and `server/Lenses.kt`). `GET /openapi.json`
describes them, and Kondor writes the description. The scripts and the stylesheets are next to the
Kotlin code that reads them. The task `pageFiles` copies them to the classpath, so the debugger works in any working
directory and in a jar.

The API: see the approved OpenAPI description,
[`OpenApiApprovalTest.description.approved`](src/test/kotlin/rego4k/debugger/server/OpenApiApprovalTest.description.approved).
`OpenApiApprovalTest` compares the description of the debugger with it, with okeydoke. If the description changes, the
test fails and writes `OpenApiApprovalTest.description.actual` next to it. Examine the difference, then rename the file
to approve it.

## Limits

- The compiler moves some terms into expressions of their own, for example a nested call. Such an expression has the
  location of its term. A step of a rule or a function marks the first character of its line.
- A builtin call that stops the evaluation with an unexpected error has no record, so a replay calls it again.
- Each step sends the trace again: 500 lines.
- The output of `print` until the step shows below the status line, at most 100 messages. The server does not write
  it to its log.
- `Debugger(rego, limits = EditorLimits(files, fileSize))` takes at most `files` files and `fileSize` characters in
  one file, the input or the query. Above the limits, an action does nothing, and the page tells why. By default, the
  debugger has no limits (`EditorLimits.NONE`).
- A replay walks at most 1000000 steps, and then it stops with an error. The budget of the `Rego` (`Budget`) also
  limits each replay, because each replay is an evaluation.

## Tests

- `DebuggerTest` tests the HTTP API in memory: the same signals give the same response from two instances, each
  command replays to its step, and a body that is not correct gets 400.
- `PageTest`, `PanelsTest`, `ReplayTest`, `CatalogTest`, `FilesTest` and `ComponentsTest` click through the page in
  `DatastarWebDriver`, a browser in memory that runs the Datastar attributes. `ReplayTest` steps through `rand.intn`
  and an in-memory `http.send` back and forth, and the handler of `http.send` gets one request. `CatalogTest` saves
  files to a `WritableCatalog` in memory (`MemoryCatalog`), with a file that changed since the page read it and a
  read-only bundle. `FilesTest` adds, renames and deletes files, with each error of a path.
- `BrowserTest` loads the page below `/debugger/` in a real headless browser: WebKit of JavaFX on Monocle. It tests what
  the driver cannot: the ES modules, the streamed responses, the keys and the colours at each key. It writes
  `build/screenshots/debugger.png`, a screenshot of the example of the debugger.
- `Browser`, in the test fixtures, is that headless browser. The tests of the demo and of the site use it too. Its
  `layoutFailures` finds a page that scrolls sideways, an element past the right edge and an image that does not load.
- `ColoursTest` and `OpaColoursTest` test the colours of Rego and JSON.
- `HostApplicationTest` mounts the debugger in a host application with its own frame, and `DebuggerModuleTest` runs it
  as a module of the decision server.
- `WorkingDirectoryTest` runs `main` in an empty directory.

## Dependencies

- [`rego4k-core`](../../core/README.md) and [`rego4k-server-core`](../core/README.md) (`api`).
- http4k-core (`api`), kotlinx.html (`api`), http4k-web-datastar (with `values4k`), http4k-api-openapi,
  http4k-format-kondor-json, and commonmark-java for the descriptions of the examples.
- The builtins of OPA, for the standalone `main`: [`rego4k-builtins-stdlib-pure`](../../builtins/stdlib-pure/README.md),
  [`rego4k-builtins-stdlib-provided`](../../builtins/stdlib-provided/README.md),
  [`rego4k-builtins-stdlib-impure`](../../builtins/stdlib-impure/README.md) and
  [`rego4k-builtins-yaml`](../../builtins/yaml/README.md).
- For the tests only: okeydoke, [`rego4k-server-policies`](../policies/README.md), [`rego4k-builtins-http4k-send`](../../builtins/http4k-send/README.md),
  `http4k-testing-webdriver-datastar`, GraalJS, `snakeyaml-engine`, and JavaFX with Monocle for the headless browser.
