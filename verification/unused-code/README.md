# unused-code

The check that fails the build if a Kotlin declaration has no use. The Kotlin compiler reports only unused local
declarations. This program reads the bytecode of the whole build, tests included, and reports each declaration that
nothing reads or calls. `./gradlew check` runs it in each module (task `unusedCode`).

It is a separate module because it is a tool of the build, not part of the library. See rule 4, "No dead code", in
[AGENTS.md](../../AGENTS.md).
