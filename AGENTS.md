# Agent instructions

These instructions are for all coding agents. `CLAUDE.md` imports this file.

Read `HANDOFF.md` first. It gives the goal, the layout and the current status.

## Writing: use Simplified Technical English

Write all prose in Simplified Technical English (STE, ASD-STE100). This includes:
- KDoc and code comments.
- Markdown files, for example `HANDOFF.md` and `bench/README.md`.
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

### Examples

| Do not write | Write |
|---|---|
| Builtins are looked up by the evaluator at call time. | The evaluator finds a builtin by its name when a policy calls it. |
| Kick off the bench, it'll take a while. | Run `./gradlew bench`. It takes about 20 minutes. |
| Validation of results happening before timing ensures correctness. | Each engine must give the correct result before the benchmark times it. |
| Defaults: no body, no else, always valued. | A default rule has no body and no `else` branch. Its head always has a value. |
