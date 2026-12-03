When an engine does almost what you need, you work around it from the outside. Each component of rego4k is an interface, and `Rego` gets its parts by constructor injection. Wrap one part, and the engine still works.

<ul class="tags" aria-label="The interfaces">
<li class="tag">Rego</li><li class="tag">Parser</li><li class="tag">Compiler</li><li class="tag">TypeChecker</li><li class="tag">Evaluator</li><li class="tag">RegoCache</li>
</ul>

A part that can change in any release has `@Rego4kVolatile`, so you opt in before you depend on it.
