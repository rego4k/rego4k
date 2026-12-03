When a policy gives a decision that you did not expect, you want to see which part of the input each step read. [Regal](https://openpolicyagent.org/projects/regal/debug-adapter) steps through a policy in your editor. `rego4k-server-debugger` steps through it in the browser, and it can run inside your own application, behind your login. It highlights the part of the input that each step reads.

Each step evaluates the query again from the start, so a step back costs the same as a step forward. [Open the debugger at demo.rego4k.dev](https://demo.rego4k.dev).
