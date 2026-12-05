We ship a batteries-included, OPA-compatible http server and command line jar that work on their own. 

But primarily we are a **toolkit** you can use to build applications that require policy-as-code as one part of a larger 
offering.

The engine, the builtins, the bundles, the servers and the debugger are **separate Maven modules**, so you add only the 
ones that you need. See [Modules](/docs/modules/).

Inside each module, components are always **interfaces** that can be swapped out. The main `Rego` engine gets its parts
by **constructor injection**. You can **wrap, replace or decorate** any part, and the engine still works.

<ul class="chips" aria-label="The interfaces">
<li><a class="chip" href="/docs/engine/#rego">Rego</a></li><li><a class="chip" href="/docs/engine/#parser">Parser</a></li><li><a class="chip" href="/docs/engine/#compiler">Compiler</a></li><li><a class="chip" href="/docs/engine/#typechecker">TypeChecker</a></li><li><a class="chip" href="/docs/engine/#evaluator">Evaluator</a></li><li><a class="chip" href="/docs/engine/#regocache">RegoCache</a></li>
</ul>

We use a `@Rego4kVolatile` annotation to indicate code that is not intended to be part of the public API, rather than 
making members `internal` or `private`. This means you can `@OptIn` and use anything we have built that you might find
useful, whether that was our intention or not.