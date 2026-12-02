# rego4k-debugger

`rego4k-debugger` is a policy debugger in the browser. It steps through the Rego while the evaluator of rego4k evaluates
it. At each step, it shows the step in the source, the bindings, the part of the input that the step reads, and the
output document as the rules make it.

![The debugger at a breakpoint on line 12. The Input panel shows the part of the input that `item.price` reads.](screenshot.png)

## Start it

```sh
./gradlew :debugger:run                 # http://localhost:8181
./gradlew :debugger:run -Pport=9000     # another port
./gradlew :debugger:runExample          # a free port, and open the example in the default browser
```

To start the example from an IDE, run `main` in `src/testFixtures/kotlin/rego4k/debugger/examples/ExampleDebugger.kt`,
with the directory of the module as the working directory. The page opens with a policy, an input and the data. Press
F11 to step into the first expression.

Then open the page in a browser. The server has the builtins of OPA: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.

The server reads its page from `src/main/kotlin/rego4k/debugger/pages`. Thus start it in the directory of the module.
The `run` task does this.

## The screen

The header has the query and the buttons. Below it, a status line shows the current step, for example
`Paused at step 23: Enter expr policy.rego:7 role in data.admins`.

The left half shows the modules:
- Before a session, each module is a text editor with a tab. The `+` tab adds a module, and a double click on a tab
  changes the name of its module. Below the modules are two editors for the input and the data, as JSON text.
- In a session, the module of the current step shows as code with line numbers. The line of the step has a yellow
  background, and a box marks the source text of the step. A click on a line number sets or removes a breakpoint,
  which shows as a red dot.
- In a session, the `Query` tab shows the query as code. The steps of the query show there, as the steps of a rule
  show in its module. A breakpoint can be on a line of the query too.
- At an `Index` step, the lines of the rules that the rule index skips are gray and struck through, with the note
  "skipped by the rule index".

The right half has these panels:
- **Step**: the current event of the trace, for example `Read input.user.roles = ["dev", "admin"]`.
- **Bindings**: the vars of the body of the step and their values.
- **Input**: the input document as a JSON tree. The part that the last read examined has a blue background, for
  example the array `input.user.roles`. The title shows the read. For a read of a local var, it also shows the part of
  the input, for example `u["admin"] = input["users"][1]["admin"]`. For a value that the policy made, see "Values that
  the policy makes" below.
- **Output document**: the values that the rules gave until now, at their paths in the data document. The last value
  has a green background. A `contains` rule makes a set, which shows as an array.
- **Data**: the base data, with the last read into `data` in blue.
- **Result**: the result of the query at the end.
- **Trace**: the last 500 steps, with a `| ` for each level of depth, as OPA's `--explain full` writes them.

The keys are the keys of the debuggers of IDEs: F11 steps into, F10 steps over, Shift+F11 steps out, and F8
continues. Ctrl+Enter starts a session. The browser keeps the modules, the query and the documents in its local storage.

## Steps

A step is one event of the tracer of core (`rego4k.evaluator.tracers`):
- A port of a node: `Enter`, `Exit`, `Redo` and `Fail`, as in OPA's trace and in the box model of a Prolog debugger.
  The nodes are the query, the bodies of rules and functions, expressions, `not`, `with`, the body of `every` for each
  element, and the bodies of comprehensions.
- `Unify`: a unification (`=` or `:=`) and the vars that it binds.
- `Read`: a ref reads a value of `input` or `data`, with the exact path of the value.
- `Value` and `Member`: the rules give a value or a member of a set to the output document.
- `Index`: OPA's rule index selects the rules that the evaluator evaluates, for example
  `Index data.app.allow: evaluates 1 of 2 rules, skips policy.rego:4`. The index skips a rule whose conditions on the
  input, the base data or the args of a function cannot hold.
- `Error`: the error that stops the evaluation.

The commands:
- **Step into** pauses at the next step.
- **Step over** pauses at the next step that is not inside the current node. On the `Enter` of an expression, it pauses
  at the `Exit` or the `Fail` of the expression.
- **Step out** pauses at the next step outside the node that holds the current step.
- **Continue** pauses only at a breakpoint. A breakpoint pauses at the `Enter` of a node on its line.
- **Stop** stops the evaluation.

Each command also pauses at a breakpoint. The **Edit** button stops the session and goes back to the editors.

## Design

### The evaluation really pauses

The server runs the evaluation of a session on a thread of its own (`sessions/Session.kt`). The tracer of the
evaluation decides at each step if the evaluation pauses. To pause, the tracer gives a snapshot of the state to the HTTP
request that waits for it, and then waits for the next command. The evaluator waits in the call of the tracer, with all
its state. There is no replay of a recorded trace.

A recorded trace is not simpler. The tracer must make the same events, and the session must record them in the same
way. Only the pause is different: a blocking queue in place of a list. But a recording must run the whole
evaluation before the first step shows, and it must keep all the events. An evaluation with many steps, or one that
does not end, needs a limit. The real pause has no such limit, and a breakpoint or a stop works at once.

### Request and response

The API is plain request and response (`server/Debugger.kt`): each command returns the snapshot at the next pause.
A stream (server-sent events or a WebSocket) is not necessary, because the evaluation runs only between a command and
the next pause, and the response of the command shows the result. The output document grows at each step, so each
snapshot holds it.

| Request | Body | Response |
|---|---|---|
| `POST /api/sessions` | `{"modules": {"policy.rego": "..."}, "query": "...", "input": "<JSON>", "data": "<JSON>", "breakpoints": [{"file": "policy.rego", "row": 7}]}` | The snapshot at the first step, with the `session` id, the `input` and the `data` |
| `POST /api/sessions/{id}/commands` | `{"command": "step_into"}`: also `step_over`, `step_out`, `continue` and `stop` | The snapshot at the next pause or at the end |
| `PUT /api/sessions/{id}/breakpoints` | `[{"file": "policy.rego", "row": 7}]` | 204 |

A snapshot holds the `status` (`paused`, `done`, `failed` or `stopped`), the number of `steps`, the `event` with its
text, depth and location, the `bindings`, the last `read` (its root and path), the `output` document, the path of the
last value that `changed`, the last lines of the `trace`, and the `results` or the `error`. See
`server/Responses.kt`. A request with an error, for example a module that does not parse, gets the status 400 and
`{"error": "..."}` with OPA's message.

A request for a session that the server does not hold gets the status 404.

### Sessions

Each tab of a browser has its own session (`sessions/Sessions.kt`). The server holds a maximum of 16 sessions. At the
limit, a new session stops the session that had no request for the longest time. The server also stops a session that
had no request for 30 minutes. A tab that closes stops its session. A stopped session ends its thread. The debugger
is a tool for one user on a local machine, so the sessions have no owner.

### The page

The page is plain HTML, CSS and JavaScript (`pages/`), with no framework and no build step. It has three views of
documents (a code view, JSON trees and a table), and each snapshot renders them again from the start. A framework or a
build tool does not make this simpler. The server reads the files at each request, so a change shows when the browser
loads the page again.

### The output document

The output document is the part of the data document that the rules made until the current step. The evaluator
evaluates a rule only when a ref reads it, so the document grows in the order of the evaluation. A value that a rule
gives inside a `with` modifier is not in it, because it comes from other documents.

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

## Tests

`DebuggerTest` tests the API with the server in memory: the first step, step into, step over, step out, continue to a
breakpoint, a change of the breakpoints, the bindings, the read paths into the input and the data, the reads of values
that the policy made, the `Index` steps, the output document while it grows, two sessions, stop, and a module with an
error. `SessionsTest` tests the limit of the sessions and the stop of an idle session.

`PageTest` loads the page from the real server in a headless browser, and clicks the buttons and the line numbers. It
examines the current line, the mark of the source text, the bindings, the highlighted path in the input, the output
document and the result. It also examines the `Query` tab, the rules that the rule index skips, a value that the
policy made, and two tabs with a session each. `screenshot.png` is the screenshot of `PageTest`. It also writes a screenshot to `build/screenshots/debugger.png`.

The headless browser (`Browser`, in the tests) is the WebKit engine of JavaFX (`WebView`) on Monocle, the headless
platform of JavaFX. It needs no display and no browser on the machine. Gradle gets the jars of JavaFX for the platform of
the machine from Maven Central.

## Dependencies

- [`rego4k-core`](../core/README.md) (`api`).
- http4k-core (`org.http4k:http4k-core`, `api`), for the server (`SunHttp`, from the JDK) and the routes.
- [`rego4k-builtins-stdlib-pure`](../builtins/stdlib-pure/README.md), [`rego4k-builtins-stdlib-impure`](../builtins/stdlib-impure/README.md) and [`rego4k-builtins-yaml`](../builtins/yaml/README.md), for the builtins of the `main` function.
- For the tests only: JavaFX (`org.openjfx:javafx-web` and its modules, for the platform of the machine) and Monocle
  (`org.testfx:openjfx-monocle`), for the headless browser.
