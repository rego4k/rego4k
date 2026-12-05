# Agent instructions

These instructions are for all coding agents. `CLAUDE.md` imports this file.

Read `HANDOFF.md` first. It gives the goal, the layout and the current status.

## Code: make it obviously correct

> "There are two ways of constructing a software design: One way is to make it so simple that there are
> obviously no deficiencies, and the other way is to make it so complicated that there are no obvious
> deficiencies." — C. A. R. Hoare

This applies to agents as much as to people. Code that passes the tests is not finished. It is finished when a
reader can see that it is correct. We care about these qualities:

1. **Simplicity.** Write the simplest code that does the job. Do not add a parameter, a property, a class or
   a layer for a possible future use. If two functions do almost the same thing, make one function.
2. **Expressiveness.** Use names from the domain (Rego, OPA, the AST). A reader must understand a function
   from its name, its parameters and its types, before they read its body.
3. **A structure that shows the domain.** A reader must see the concepts of the domain from the file system,
   before they read a line of code.
   - Make a package for each concept, and a file for each class or each part of a concept.
   - Give files and packages the names of the concepts. For example, `parser/` and `compiler/resolution/`
     have the same structure as `ast/`.
   - Give a package a plural name, for example `values`, `builtins` and `bundles`. A package that holds a tool has the
     name of the tool: `parser`, `compiler`, `evaluator`. An abbreviation, such as `ast`, keeps its name.
   - If a file gets long, or if it holds more than one concept, divide it.
   - A package has a maximum of 7 Kotlin files. If you divide a file, also examine the size of its package.
     If the package gets too large, divide it into packages for its concepts. `./gradlew check` fails for a package
     with more than 7 files (task `packageSize`), unless `large-packages.txt` allows it. Allow a package only if each
     of its files is an example of the same kind of thing, as in `rego4k.values`.
   - Each directory with a `build.gradle.kts`, and each directory above it, has a `README.md` that explains its
     bounded context: the problem that it solves, its concepts, and why it is separate. `./gradlew check` fails
     without one (task `readmes`). Below the directory of a module, the packages and the KDoc explain the code.
   - `modules/README.md` shows a tree of the main packages of each module. If you add, move or remove a package,
     change its line in the tree. `./gradlew check` fails if a tree is not correct (task `packageTree`).
   - Put all the build configuration that two or more modules share in a convention plugin in `gradle/plugins`.
     Thus most module build files hold only dependencies. Put configuration that only one module needs in the
     `build.gradle.kts` of that module.
   - Do not use a `resources` source set. Put a file that code or a test reads next to the Kotlin file that reads it,
     and read it by its path. Gradle runs tests and `JavaExec` tasks in the directory of the module.
4. **No dead code.** Delete code that nothing uses. Do not keep code "in case". The git history keeps it.
   - `./gradlew check` fails if a declaration has no use (`verification/unused-code`). A use in a test counts:
     test each public declaration that the library code does not use.
   - Do not suppress the check. Delete the declaration, or use it.
   - `./gradlew check` also fails for an import that the file does not use (task `unusedImports`). An unused import
     can hide a dependency that the package rules forbid, because ArchUnit reads only the bytecode.
   - In a program that the site shows, put a comment on its own line above the code that it explains.
5. **No warnings.** The compiler treats all warnings, the extra warnings included, as errors. Correct the cause.
   Do not suppress a warning unless the code cannot be correct in a different way (for example an unchecked
   cast of parsed YAML). Then put the suppression on the smallest declaration.
6. **Show that a refactor keeps the behaviour.** The conformance suite must pass. For a large refactor of the
   parser or the compiler, also compare the old and the new code on many inputs, and include inputs that fail.
7. **Each component is an interface, and the user composes the system.** A user must be able to replace or
   decorate each part of rego4k, and still build a working system from the parts by constructor injection.
   - Make each component an interface, even when it has only one implementation: for example `Rego`, `Parser`,
     `Compiler`, `TypeChecker`, `Evaluator` and `RegoCache`. Data (values, the AST, compiled policies) stays data.
   - Give the default implementation through `Companion.invoke`, so that `Parser()` reads like a constructor. If the
     default has no state, make it an `object`. Use this pattern for each default implementation.
   - Give a component its parts as constructor parameters, with the defaults as default values. Do not create a
     part inside a component where a user cannot replace it.
   - Do not use a nullable part for "no part". Give a no-op implementation, for example a cache that keeps nothing.
8. **Make the code available to the user.** Do not make a declaration `internal` or `private` to hide it from the
   users. A user can find a use for a part that we did not expect, and we want rego4k to be as useful as possible.
   - Make a declaration `private` only if a use from outside is dangerous, for example a function that breaks an
     invariant of its class. Say why in its KDoc.
   - A helper that only its own file uses, and that is a step of one algorithm in that file, can stay `private`.
     First ask: "Would a user wish that they could call this function?" If the answer is yes, make it public, and
     mark it `@Rego4kVolatile` if it can change.
   - Mark a declaration that is volatile (it can change in any release, and it is not part of the stable API)
     with `@Rego4kVolatile`. This annotation requires an opt-in (`@OptIn(Rego4kVolatile::class)`), so a user
     must decide to depend on it. Internal components, for example the `TypeChecker` interface, are volatile.
   - A user can choose an option that is sometimes dangerous. If an option can expose data or weaken a check, start
     its name with `dangerously`, for example `dangerouslyAllowDataInAttestations` and the CLI flag
     `--dangerously-allow-data-in-attestations`. Its KDoc, the help of its flag, the README and the site docs must
     say in plain words what can leak or go wrong, to whom, and when it is safe to turn it on.
9. **Test each page as a user uses it.** Test each page of the demo and of each server module with http4k's
   `DatastarWebDriver` (`http4k-testing-webdriver-datastar`).
   - Open the page as a user does: from the navigation or from a link, not only from a URL with all its parameters.
   - Use the controls as a user does: type, clear a field, choose, click. Then check what the page shows.
   - Test the first view of a page, before the user types anything. Test each control with an empty field too.
   - A test of a route alone does not show that its page works. If you add or change a page, add or change its test.
10. **Do not write JavaScript outside a Rocket web component, except the small script in the head that sets the theme
    before the first paint.** Rocket is the web component layer of Datastar, in `datastar.js` of the debugger.
    - Put the script of a component in the package `scripts` of `rego4k-server-debugger`, with an entry in `Script`.
      The server writes the markup of the component with kotlinx.html. Keep its state in Datastar signals.
    - Keep each `data-*` expression to one short action or condition. Put longer code in a component.
    - Test each component in the headless browser (`BrowserTest`), with no messages in the console.
11. **Keep the public API ergonomic from Java.** Java callers must be able to use every public, non-`@Rego4kVolatile`
    API without Kotlin stdlib wrappers or internal markers. `./gradlew check` enforces the bytecode rules below on each
    library module (task `javaInterop`).
    - Do not use `@JvmInline value class` in a public, non-`@Rego4kVolatile` API. Use a regular `data class` instead.
    - Put `@JvmOverloads` on each public constructor and function whose trailing parameters have default values.
    - Put `@JvmStatic` on `Companion.invoke` (with `@JvmName("create")` or `@JvmName("of")`) and on companion factories.
      Put `@JvmField` on public companion constants such as `EMPTY`, `NONE` and `UNLIMITED`.
    - Give each top-level file with Java-callable extension functions a clean `@file:JvmName` (for example
      `PureBuiltins`, `StandardRego` and `BundleShaking`), and add a Java-friendly overload when an extension takes a
      marker object or hides varargs.
    - Provide `java.time.Duration` and `java.util.regex.Pattern` bridges alongside `kotlin.time.Duration` and
      `kotlin.text.Regex`, and provide `java.util.function` overloads where a Kotlin callback returns `Unit` or lives in
      a `Map`.
    - Test new public entry points from Java in `site/examples/src/test/java/rego4k/examples/java/`.

## Commits: make small, frequent commits

- Commit each change when it is complete and `./gradlew check` passes.
- Do not ask the user before you commit.
- Put one change in each commit. If a task has many steps, commit after each step.
- Before you commit, run `./gradlew check`.
The pre-commit hook runs `./gradlew check fuzzGate`. The fuzz gate fails if rego4k has a new difference from OPA, or if
a known difference is gone. See "The fuzz gate" in `verification/fuzz/README.md`. Do not use `git commit --no-verify` to skip it.

A small commit is easier to review and to understand. If a change is wrong, a small commit makes us discard less code.

## Writing: use Simplified Technical English

The pages of the site (the Markdown of `site/content/pages` and `site/content/home`, and the text of `HomePage`) do not
use Simplified Technical English. They follow the voice in `site/content/VOICE.md`. Rule 16 below applies to them too.

Write all other prose in Simplified Technical English (STE, ASD-STE100). This includes:
- KDoc and code comments.
- Markdown files, for example `HANDOFF.md` and `verification/benchmark/README.md`.
- Commit messages.
- Messages to the user.

Code, identifiers, Rego and command lines are not prose. Do not change them to obey these rules.

### Rules

1. Write short sentences.
   - An instruction has a maximum of 20 words.
   - A description has a maximum of 25 words.
2. Write about one topic in each sentence.
3. Use the active voice. Write "The compiler resolves the names", not "The names are resolved".
4. Write instructions in the imperative. Write "Run `./gradlew test`", not "You should run `./gradlew test`".
5. Put a condition first in a sentence. Write "If the body fails, the evaluator tries the `else` branch."
6. Use one word for one meaning, and one meaning for each word.
   - Do not use a synonym to get variety.
   - Use the names that the code uses, for example "builtin", "rule", "module" and "case".
7. Use simple verbs, not phrasal verbs or nouns made from verbs.
   - Write "start", not "kick off".
   - Write "examine", not "carry out an examination of".
8. Use articles ("a", "an", "the") and short connecting words. Do not write in note form.
9. Do not use "-ing" words as nouns or after a noun. Write "to compile the query", not "compiling of the query".
10. Use a list for a sequence of steps. Put one step in each item, in the order of the steps.
11. Make a paragraph about one topic. A paragraph has a maximum of 6 sentences.
12. Give numbers and units exactly, for example "2538 cases" and "20 ms". Do not use "a lot of" or "very".
13. Use technical names (names of classes, files, tasks, flags) as they are. Put them in backticks.
14. Do not limit the words to the dictionary of STE. Use the plain word that a native speaker uses, for example
    "even when", not "also when". The rules above make the text clear. A restricted dictionary only makes it odd.
15. Use "will" for an action in the future. Write "The README will explain it", not "The README explains it" for a
    README that does not exist yet.
16. Do not write like a language model. These are its tells:
    - lists of negatives, such as "with no server, no port and no network";
    - reframes, such as "X, not Y" used as a slogan;
    - the words "load-bearing", "unlock", "seamless" and "blazing";
    - selling: state the facts, and let the reader judge them;
    - staccato runs of short fragments, and em dashes;
    - superlatives that we cannot verify, such as "the only library that";
    - "asks" for a program that calls a service: write "calls", "evaluates" or "gets".
    - "tells" for a text that explains: write "explains", "shows", "says" or "describes".

### Examples

| Do not write | Write |
|---|---|
| Builtins are looked up by the evaluator at call time. | The evaluator finds a builtin by its name when a policy calls it. |
| Kick off the bench, it'll take a while. | Run `./gradlew bench`. It takes about 20 minutes. |
| Validation of results happening before timing ensures correctness. | Each engine must give the correct result before the benchmark times it. |
| Defaults: no body, no else, always valued. | A default rule has no body and no `else` branch. Its head always has a value. |
