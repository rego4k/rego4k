When an engine does almost what you need, you work around it from the outside.

rego4k is a set of parts that you compose. The engine, the builtins, the bundles, the servers and the debugger are **separate Maven modules**, so you add only the ones that you need. See [Modules](/docs/modules/).

Inside the engine, each component is an **interface**, and `Rego` gets its parts by **constructor injection**. **Wrap** one part, and the engine still works.

<ul class="chips" aria-label="The interfaces">
<li><a class="chip" href="/docs/engine/#rego">Rego</a></li><li><a class="chip" href="/docs/engine/#parser">Parser</a></li><li><a class="chip" href="/docs/engine/#compiler">Compiler</a></li><li><a class="chip" href="/docs/engine/#typechecker">TypeChecker</a></li><li><a class="chip" href="/docs/engine/#evaluator">Evaluator</a></li><li><a class="chip" href="/docs/engine/#regocache">RegoCache</a></li>
</ul>

A part that can change in any release has `@Rego4kVolatile`, so you **opt in** before you depend on it.
