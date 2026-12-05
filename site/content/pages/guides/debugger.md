# The debugger and the demo

When a Rego policy gives an answer you didn't expect, it can be tricky to work out why.

[`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) lets you step through the policy in your browser. At each
step you can see the part of the input that it reads, the values of the variables, and the output so far.

<figure class="screenshot"><img class="light" src="/images/debugger-light.png" width="1400" height="900" alt="The debugger of the demo paused at a breakpoint on line 12 of approval.rego, not money.within_limit(...), for an order of 2500 over the limit. The code view marks the line, and the Input panel marks the part of the input that the line reads."><img class="dark" src="/images/debugger-dark.png" width="1400" height="900" alt="The debugger of the demo paused at a breakpoint on line 12 of approval.rego, not money.within_limit(...), for an order of 2500 over the limit. The code view marks the line, and the Input panel marks the part of the input that the line reads."></figure>

## Try it in the demo

The quickest way to see it is [demo.rego4k.dev](https://demo.rego4k.dev). The demo runs our decision server with all its
modules, and has **7 bundles** that show real uses of Rego.

For each policy, you can read the files, pick an example input, and ask the server for a decision or a
[signed decision](https://demo.rego4k.dev/signed-decisions). You can also open any example in the debugger:

1. Click **RBAC for an HTTP API**, then the example `carol-deletes-a-user`, then **Ask the decision server**.
2. Click **Decide** or press Ctrl+Enter to see the decision.
3. Click **Signed**, then **Decide**, then **Verify** to see the signed decision and its verification.
4. Click **Open in the debugger**. Press Ctrl+Enter to start, then F11 to step.

You can also run the demo on your own computer. You'll need JDK 21, a clone of the repository, and
[just](https://just.systems/), a command runner:

```sh
just demo                         # http://localhost:8181
./gradlew :demo:run -Pport=9000   # another port
```

The README of the [demo](demo/README.md) has more on what it can do.

## Step through a policy

If you want to learn your way around the debugger, we have a small example for that. Run `just demo-debugger` or
`./gradlew :server-debugger:runExample`, and it opens in your browser. The first start compiles everything, so it can take a
minute. After that, it takes about 3 seconds.

The policy has two rules. `allow` reads the roles of the user, and `deny` reads the price of each item.

1. Press Ctrl+Enter (or click **Debug**) to start a replay of the query `data.app`.
2. Press F11 a few times. The code view marks each step, and the call stack on the right gets a row for it. When you get to
   `some role in input.user.roles`, the tree of the input opens at `input.user.roles[0]` and highlights it, and `role`
   appears in the locals.
3. Click the line number of `item.price > 100` (line 12) to set a breakpoint, then press F8. The debugger stops there once
   for each item. Press F11 until it reads the price, and you'll see `input.items[0].price` highlighted, then
   `input.items[1].price`.
4. Press F8 again, and open **Output document** in the variables. You can watch `deny` grow: `"item b costs too much"`.
5. If you go too far, click **Step back**.

Stepping back costs the same as stepping forward, because each step evaluates the query again from the start. It also means
that the server doesn't need to keep any state.

## Put it in your application

The debugger is an ordinary `HttpHandler` from [http4k](https://www.http4k.org/), a Kotlin library for HTTP. So you can
serve it on its own:

```kotlin debugger-alone
```

Give its `Rego` a `RegoCache`, as we do here. Without one, every step compiles all the modules again.

But you probably want the debugger on one of your own pages, next to the rest of your application. For that, you need to
give it:

- a `BundleCatalog`: your bundles, with their modules, data files and example inputs
- a `PageFrame`: your page around the debugger
- a path

```kotlin debugger-host
```

Your frame must call `debugger.head` in the `head` and `debugger.content` in the `body`. The debugger only ever changes
elements inside its own content, so it leaves your navigation and breadcrumbs alone.

The URL of the page must end with `/`. If someone leaves it out, `Mount` redirects them.

You can also link straight to a policy. `GET /admin/policies/debug/?bundle=authz&query=data.authz.allow` opens the bundle
`authz` with that query.

The code in this section comes from [a complete program](site/examples/src/main/kotlin/rego4k/examples/debugger).

## On the decision server

If you already run [a decision server](/guides/server/), add `DebuggerModule.module` to it. Your users can then debug the
bundles that the server hosts, behind the same authentication as everything else.

```kotlin debugger-module
```

## Example inputs

It's much easier to start debugging if you have an input to hand. The debugger shows a button for each example input it
finds, above the input editor. They come from two places, in this order:

1. Your **test rules**: each constant `with input as {...}` in a rule whose name starts with `test_`.
2. The files **`examples/<name>.input.json`**, in any directory of the bundle. [OPA](https://www.openpolicyagent.org)
   ignores these files, so it's safe to leave them in there.

The README of [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) lists all the keys. It also explains how to
change the look of the debugger with `DebuggerComponents`, and how to use parts of it on your own pages.
