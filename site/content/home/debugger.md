When a policy gives a decision that you did not expect, you want to see which part of the input each step read. [Regal](https://openpolicyagent.org/projects/regal/debug-adapter) steps through a policy in your editor. `rego4k-server-debugger` steps through it in the browser, and it can run inside your own application, behind your login. It highlights the part of the input that each step reads.

The debugger is a set of http4k routes and kotlinx.html components, and Datastar updates the page in the browser. Mount `DebuggerModule` below a path of your own application, in your navigation, or run it as a server of its own with `rego4k run --server --with-debugger`. `DebuggerComponents` lets you redraw any part of the page.

Each step evaluates the query again from the start, so a step back costs the same as a step forward. [Open the debugger at demo.rego4k.dev](https://demo.rego4k.dev).
