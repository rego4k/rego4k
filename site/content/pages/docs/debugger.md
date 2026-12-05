# The debugger

If you've ever stepped through Kotlin in an IDE, you already know how to use this. The debugger steps through the
evaluation of a Rego policy, in your browser.

At each step you can see the **line** in the source, the values of the **vars**, the **part of the input** that the step
reads, and the **output document** as the rules build it up.

It's an [http4k](https://www.http4k.org) `HttpHandler` from
[`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger), so you can serve it on its own or put it inside your
own application. If you only want to try it, start with [the guide](/guides/debugger/).

<figure class="screenshot"><img class="light" src="/images/debugger-light.png" width="1400" height="900" alt="The debugger of the demo paused at a breakpoint on line 12 of approval.rego, not money.within_limit(...), for an order of 2500 over the limit. The code view marks the line, and the Input panel marks the part of the input that the line reads."><img class="dark" src="/images/debugger-dark.png" width="1400" height="900" alt="The debugger of the demo paused at a breakpoint on line 12 of approval.rego, not money.within_limit(...), for an order of 2500 over the limit. The code view marks the line, and the Input panel marks the part of the input that the line reads."></figure>

## Run it alone

Each step **compiles the modules again**, so give the engine a `RegoCache`. The **cache** makes that free.

```kotlin debugger-alone
```

The **keys** are the same as in most IDE debuggers: **F11** steps into, **F10** steps over, **Shift+F11** steps out, and
**F8** continues. Click the number of a line to set a **breakpoint**. If you go too far, **Step back** goes back one
step.

The **layout** is like an IDE's too. On the left, you can switch between the bundles and the files, or close the panel
if you need the space. The query and the step buttons are above the code. On the right, there are three sections:

- **Variables** shows the locals, the input, the data, the output document and the result as trees that you expand.
- **Call stack** has a row for each step, with its operation, its expression and its file and line. Click a row to go to
  its step.
- **Breakpoints** lists the breakpoints, and removes one.

## On the pages of your application

Your users probably don't want to leave your application to debug a policy. To put the debugger on one of your own
pages, give it three things:

- a `BundleCatalog` with your **bundles**
- a `PageFrame` with **your page** around the debugger
- a **path** for `Mount`

```kotlin debugger-host
```

Your frame must call `debugger.head` in the `head` and `debugger.content` in the `body`. The debugger **only changes
elements inside its own content**, so it leaves your navigation and breadcrumbs alone.

It also only uses **relative URLs**, so it works below any path, as long as the URL of the page **ends with `/`**.

If you want to link to a policy from somewhere else, `GET <path>/?bundle=authz&query=data.authz.allow` opens a bundle
with a query. The user can then pick one of the bundle's **example inputs** from the buttons above the input editor.
These are the constant inputs of its test rules, and its files `examples/<name>.input.json`.

## On the decision server

If you run a [decision server](/docs/server/), add `DebuggerModule.module(bundles)` to it. The debugger then offers the
**hosted bundles**, and your **authentication filter** checks its requests too.

```kotlin debugger-module
```

## Your own look

You probably have a design of your own, and the debugger shouldn't stick out. There are three ways to change its look,
depending on how far you want to go: change the colours and fonts, redraw some of the parts, or put your own page around
it.

### The colours and the fonts

Each colour, font and radius comes from a **design token**. That's a custom property of `tokens.css` in
`rego4k-server-core` (`Tokens` of the package `rego4k.server.styles`). The tree shaking page and the page of the OpenAPI
descriptions use the same tokens.

The tokens have a **light and a dark theme**. The dark theme applies when the system prefers it and `<html>` has no
`data-theme="light"`, or when `<html>` has `data-theme="dark"`, as on this site.

| Token | What it colours or sets |
|---|---|
| `--bg`, `--panel` | The page, and a panel on it: the explorer, an editor, the code view |
| `--text`, `--muted`, `--border` | The text, the text of less importance, and the lines |
| `--accent`, `--accent-text` | The accent, for example the **Debug** button, and the text on it |
| `--current`, `--current-text` | The line of the current step, and the box around the source text of the step |
| `--read`, `--read-border` | The part of the input or the data that the last read examined |
| `--changed`, `--added`, `--deleted` | A value that a rule gave, an added line, a deleted line |
| `--breakpoint`, `--error` | A breakpoint, and an error |
| `--tok-keyword`, `--tok-string`, `--tok-number`, `--tok-comment`, `--tok-var`, `--tok-operator`, `--tok-punctuation` | The tokens of Rego and JSON |
| `--selection`, `--shadow` | The selected text of an editor, and the shadow of a list over the page |
| `--sans`, `--mono` | The font of the text and the font of the code |
| `--radius-mark`, `--radius-control`, `--radius`, `--radius-group` | The radius of a mark, a small control, a panel, a group of controls |

To change them, write **your own stylesheet**. The pages load it after the default tokens, so you only need the ones
that you want to change. `DebuggerModule.module`, `TreeShaking.module` and `ApiDocs.module` all take the same `tokens`.

```kotlin docs-debugger-tokens
```

### The parts

If you want to change the **HTML** as well, use [`DebuggerComponents`](decl:DebuggerComponents). It has one kotlinx.html
function for each part of the debugger. `DefaultComponents` is the look in the screenshot, and you can make a
**subclass** that only redraws what you don't like, for example the toolbar above the code:

```kotlin docs-debugger-components
```

You can also use the parts without the debugger, to show the **files of a bundle** on your own pages. The demo does this
on the page of each policy.

### The page around it

`PageFrame` puts **your page** around the debugger. This one adds a header, and also sets a few tokens on the `main`
element:

```kotlin docs-debugger-frame
```

## The web components

We try to avoid JavaScript, but some things can't be done without it. Where we need it, we put it in a **web component**
of [Rocket](https://data-star.dev/reference/rocket), the components of Datastar. The server writes the element and its
children with kotlinx.html, and a script defines the tag in the browser.

You can use these components on your own pages too:

| Tag | Script | Attributes and signals | Kotlin |
|---|---|---|---|
| `<rego-editor>` | `rego-editor.js` | `language` (`rego`, `json` or `text`) and `errors` (the id of the element with the parse errors). The `textarea` binds the signal of its field. | `textEditor` |
| `<request-failure>` | `request-failure.js` | None. It shows a message when the request of an action fails. | `requestFailure` |
| `<scroll-into-view>` | `scroll-into-view.js` | None. The element is hidden, and the box around its parent scrolls to it. | `scrollIntoView` |
| `<theme-switch>` | `theme-switch.js` | The action `@choose(choice)`, and the local signals `$$choice` (`light`, `dark` or `system`) and `$$dark`. Your page writes the buttons. | `Themes` |

The debugger and the tree shaking page load each script, and serve it next to `datastar.js` (`Script` in
`rego4k.debugger.scripts`). So if you're writing a `PageFrame`, they're already there. On any other page:

1. **Write** the element with the Kotlin function in the table, or with `webComponent(tag) { ... }`.
2. **Load** `datastar.js` and the script of the component as modules in the `head` of the page.
3. **Serve** the scripts with `Script.route`, or load them from the path of the debugger.

`<theme-switch>` sets `data-theme` on `<html>`. To stop the page from flashing in the wrong theme, the small inline
script `Themes.FIRST_PAINT` sets the stored theme before the first paint. Write it with `firstPaint()` at the start of
the `head`.

If your Content-Security-Policy allows no inline script, add the hash `Themes.FIRST_PAINT_SOURCE` to `script-src`.
Datastar needs `'unsafe-eval'`.

## The routes and the signals

The debugger keeps **no state on the server**. Everything about a debug session is in the **Datastar signals** of the
page: the files, the query, the input, the breakpoints, the current step and the recorded values of the replay. So if
you run several instances of the server, any of them can answer any request.

Each **action** is a Datastar `@post` to a **route** relative to the page, for example `api/commands/step_into`,
`api/breakpoints` or `api/edit` (`Action` in `rego4k.debugger.models`). The request sends all the signals, and the
response **patches** the signals and the page.

This means that you can build a **completely different UI** on the same routes:

1. **Implement** `DebuggerComponents`, or make a subclass of `DefaultComponents`. Each function draws one part from its
   typed model, and `layout` places the parts.
2. **Start** each action with `on(action)`, and bind each text field with `bind(field)`. The models give you the actions
   and the fields, so you don't need to know the routes.
3. **Give** the components to `Debugger(rego, components)`, and put the page in your own layout with `PageFrame`.

Each response replaces the element with the id `debugger`, so your components can't change the ids that a response
patches. `ComponentsTest` steps through a policy with other components, if you'd like to see an example.

The README of [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) lists the parts, and explains how the
debugger works.
