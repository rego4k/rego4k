Learning Rego, or understanding a specific Rego policy, can be tricky. Datalog and logic programming languages are not 
widely used and don't feel like other languages.

The [Rego playground](https://play.openpolicyagent.org/) is a fantastic **online** tool, especially if you switch on the 
coverage option to see which lines executed. 

**Offline**, [Regal](https://openpolicyagent.org/projects/regal/debug-adapter) gives an even better user experience in VS Code: you can step through Rego and see the policy
building up the output, reading sections of the input, the compiler assigning temporary variables and so on. It's a
wonderful way to learn the language.

But if we want to offer users a step-through debugging experience over a Rego policy inside a Rego-focused website there
is no offering we could find. Especially one with tight control over styling and the ability to embed the Rego debugger
inside a richer user experience.
 
**[`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger)** can run inside your own application and provides the same step-through debugging
capability as Regal. 

The debugger is a set of [http4k](https://www.http4k.org/) routes and kotlinx.html components. [Datastar](https://data-star.dev/), a small JavaScript library 
for pages that the server renders, updates the page in the browser.

The **routes** are simple and stateless, and use no JavaScript outside Datastar. 

You can restyle the debugger using [kotlinx.html](https://kotlinlang.org/docs/typesafe-html-dsl.html) templates inside
`DebuggerComponents`, and the same routes drive a **different UI**. See [The routes and the signals](/docs/debugger/#the-routes-and-the-signals). Or you
can remix the whole experience yourself by using the same step-through debugger functionality.

**Mount** `DebuggerModule` below a path of your own application, in your navigation, or **run** it as a server of its 
own with `rego4k run --server --with-debugger`.

[→ Open the debugger at demo.rego4k.dev](https://demo.rego4k.dev).