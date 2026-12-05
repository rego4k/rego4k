# The voice of the site

The owner's text on the home page sets the voice of the site. Before you write a page, read
[`shaking.md`](home/shaking.md), [`deterministic.md`](home/deterministic.md), [`debugger.md`](home/debugger.md) and
[`parts.md`](home/parts.md). They're better teachers than this list.

Write like an engineer explaining something to a colleague.

- **Start from what the reader has or knows.** Describe their situation, their problem, or how Rego works. Then say what
  rego4k does about it. If the point is simple, say it straight away.
- **Give the reason and the consequence.** "The source code in the shaken bundle is much easier for users to read
  and understand, because there's less of it."
- **Use everyday words.** Write "this quickly gets tedious" or "this is a waste". Contractions are normal, and so are
  sentences that start with "But", "And" or "So".
- **Let sentences flow.** A paragraph has one to three of them, joined with "so", "because", "if" and "which". A chain of
  short statements is hard to read.
- **"You" are the reader, and "we" are the people who make rego4k.** "We" can also be you and us, looking at the same
  problem: "sometimes we want to use the bundle in a context that…".
- **Be generous and honest about other tools, OPA included.** Say what they do well, then what's missing. Say what rego4k
  can't do too. Praise other people's work, and only describe our own.
- **Leave things out.** Cut jargon, boilerplate, and details that the reader doesn't need yet. Use bold for the few words
  that a reader looks for, and a list only for things that really are a list.

Some things don't change:

- The facts stay exact: numbers, limits, flags, names and claims.
- Tables, specifications and the descriptions of divergences can stay terse. The voice is for the text around them.
- Don't write like a language model. Rule 16 in [`AGENTS.md`](../../AGENTS.md) lists the tells.
- Use British spelling.

## Before and after

These are real changes from the home page.

**Start from the reader's situation.**

> Before: Teams share a `lib` directory of Rego, and each service bundles all of it. A change to any shared rule then
> changes the hash of each bundle.
>
> After: It's common for teams to have a library of Rego files containing shared utility rules.
>
> Often all the rules are added to every bundle. But sometimes we want to use the bundle in a context that will only ever
> care about one or two entrypoints.

**Say why, and what it means for the reader.**

> Before: A part that can change in any release has `@Rego4kVolatile`, so you opt in before you depend on it.
>
> After: We use a `@Rego4kVolatile` annotation to indicate code that is not intended to be part of the public API, rather
> than making members `internal` or `private`. This means you can `@OptIn` and use anything we have built that you might
> find useful, whether that was our intention or not.

**Be fair to OPA, and give the reason that it isn't enough.**

> Before: OPA can limit a policy to a list of builtins by name, in a capabilities file.
>
> After: OPA _can_ limit a policy to a list of builtins by name, in a capabilities file. But this obscures intent, requires
> maintenance as the standard builtins change over time, and doesn't cover custom builtins.

**Use the words that a colleague would use.**

> Before: If `opa test` runs apart from your build, run it in the build. Each Rego test becomes a JUnit test, so Gradle and
> the IDE show it next to your Kotlin tests.
>
> After: Running `opa test` on a JVM codebase requires two tools. Instead, you can use rego4k to run your policies via
> JUnit, so Gradle and the IDE show policy tests right next to your other tests.
