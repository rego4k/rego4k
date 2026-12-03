# rego4k docs

The docs are the technical reference of rego4k: the engine and its parts, the values, the queries, the builtins, the
bundles, the servers, the tests, the command line, and the relation to OPA. The guides show one task from start to
end. The docs tell how each part works, and how to replace it.

## The code on these pages

Each block of Kotlin and Rego on these pages is a part of a program in
[`site/examples`](site/examples/README.md). The generator of the site reads the lines between `// example <name>` and
`// example end` from the program. Below each block, a link goes to these lines on GitHub. A test runs each program
and examines its result, in each build. Thus a page cannot show code that does not compile, or code that gives another
result. A test of the site fails if a page of the docs has a block of Kotlin or Rego that is not from `site/examples`.

The programs read the policy of the guides, `authz.rego`. An admin can do anything, and a viewer can read:

```rego guide-policy
```

