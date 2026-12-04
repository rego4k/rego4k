# The debugger

The debugger steps through the evaluation of a policy in the browser, as an IDE steps through Kotlin. At each step it
shows the line in the source, the bindings of the vars, the part of the input that the step reads, and the output
document as the rules make it. It is an http4k `HttpHandler` in `rego4k-server-debugger`, with Datastar in the page.

<figure class="screenshot"><img src="/images/debugger.png" width="1400" height="900" alt="The debugger of the demo paused at a breakpoint on line 12 of approval.rego, not money.within_limit(...), for an order of 2500 over the limit. The code view marks the line, and the Input panel marks the part of the input that the line reads."></figure>

## Run it alone

Give the debugger an engine with a `RegoCache`. Each step compiles the modules again, and the cache makes that free.

```kotlin debugger-alone
```

The keys are the keys of IDE debuggers: F11 steps into, F10 steps over, Shift+F11 steps out and F8 continues.
**Step back** goes back one step. A click on the number of a line sets a breakpoint.

The page has the layout of an IDE debugger. The panel on the left has a tab for the bundles and a tab for the files, and
it closes. The query and the step buttons are above the code. On the right, the section **Variables** shows the locals,
the input, the data, the output document and the result as trees that you expand. The section **Call stack** has a row
for each step, with its operation, its expression and its file and line. Click a row to go to its step. The section
**Breakpoints** lists the breakpoints, and removes one.

## On the pages of your application

Give the debugger three things: a `BundleCatalog` with your bundles, a `PageFrame` with your page around the debugger,
and a path for `Mount`.

```kotlin debugger-host
```

The frame must call `debugger.head` in the `head` and `debugger.content` in the `body`. Each action of the page patches
only elements inside the content, so your navigation and breadcrumbs stay. The page uses only relative URLs, so it
works below any path. The URL of the page must end with `/`.

`GET <path>/?bundle=authz&query=data.authz.allow` opens a bundle with a query. The example inputs of a bundle show as
buttons above the input editor: the constant inputs of its test rules, and its files `examples/<name>.input.json`.

## On the decision server

`DebuggerModule.module(bundles)` puts the debugger on the decision server, with the hosted bundles as its catalog. The
authentication filter of the server checks each request to the debugger too.

```kotlin debugger-module
```

## Your own look

The stylesheets of the debugger take each colour and font from a custom property, for example `--bg`, `--panel`,
`--accent` and `--mono`. Set them on an element around the debugger. `DebuggerComponents` changes the HTML of the parts
of the debugger. It has one kotlinx.html function for each part, and `DefaultComponents` is the look of the screenshot.
A subclass can draw one part again, for example the toolbar above the code:

```kotlin docs-debugger-components
```

`PageFrame` puts your page around the debugger. This frame adds a header, and sets the colours and the fonts on the
`main` element:

```kotlin docs-debugger-frame
```

The parts can also show the files of a bundle on your own pages, without the debugger. The demo does this on the page
of each policy. The README of [`rego4k-server-debugger`](modules/server/debugger/README.md) lists the parts, and tells
how the debugger works.
