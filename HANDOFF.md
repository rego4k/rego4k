# rego4k — session handoff

If you continue the work in a new session, read this file first. For example, read it when you start a session in the devcontainer.

## Goal
Make an idiomatic Kotlin library for Rego (OPA v1 syntax).
- **Parser:** Use parser4k (`dev.forkhandles:parser4k`), not ANTLR.
  - The user knows the author of parser4k well.
  - The user has a fork at `git@github.com:savagematt/forkhandles.git`.
  - If parser4k does not have a feature, do not work around the gap. Add the feature to the fork, with one branch for each feature, so that upstream can accept it.
- **JSON:** The engine works on `Value`s. The `rego4k-http4k-json` module converts the nodes of any http4k `Json<NODE>` (Jackson, Gson, Moshi, ...) to Values and back. Core has no JSON library.
- **Scope (user decision):** rego4k must give the same results as OPA for the whole language and all of OPA's
  builtins. The goal is to pass all of OPA's conformance suite, and it passes all 2538 cases. The exclusion list in
  `OpaConformanceTest` is empty, and it must stay empty.
  - Each builtin area is in `rego4k-builtins-stdlib-pure`, `-provided` or `-impure`, with only the JDK: for example
    JWT, X.509 and the other crypto, GraphQL (its own parser), JSON Schema, `net.cidr_*`, `time.*`, `uuid.*`, the AWS
    providers and `rego.metadata.*`/`rego.parse_module`.
  - If a builtin area needs a third-party library, put it in its own module below `modules/builtins`, as
    `rego4k-builtins-yaml` (snakeyaml) and `rego4k-builtins-re2` (re2j) do. Then an application gets the library only
    if it adds the module.
- The root package is `rego4k` (not `dev.rego4k`).

## Conformance suite
- `./gradlew test` runs `fetchOpaTests`. This task does these steps:
  1. It downloads the OPA `$opaVersion` tarball from codeload.github.com. `gradle.properties` sets `$opaVersion`. The current value is v1.23.0.
     `-PopaVersion=<tag>` gives a different version. The workflow `opa-latest` uses it for the latest release of OPA.
  2. It extracts `v1/test/cases/testdata/v1` into `<module>/build/opa-tests/<version>`.
- The suite has 2538 cases in approximately 150 directories. Each YAML file holds a `cases:` list. Each case has these fields:
  `note, query, modules[], data, input, input_term, want_result (list of binding maps), want_error_code,
  want_error (substring), strict_error, sort_bindings, ignore_generated_vars, env`.
- The semantics come from `v1/topdown/exported_test.go` in OPA:
  - The harness compares the results as a **set** of binding objects.
  - If `sort_bindings` is set, the harness sorts the array values of the bindings before it compares them.
  - If `ignore_generated_vars` is set, the harness removes the bindings whose names start with `__localq`. The compiler gives the `:=` vars and the `some` vars of a query the new names `__localqN__`, as OPA does.
  - All modules of the OPA cases compile, because OPA uses MustCompile. A case of rego4k in `cases/` can expect a compile error.
  - If a builtin gives an error, the result is **undefined**. But if `strict_error` is set, the error stays:
    - For an operand type error, the code is `eval_type_error`. For all other builtin errors, the code is `eval_builtin_error`.
    - The message is `"<name>: <msg>"`.
  - A conflict (`eval_conflict_error`) always causes an error.

## Status (2026-11-27)
- **The user changed the goal:** First, finish the parser. Then make the *full* OPA suite pass, so the exclusion list is empty.
  - JDK crypto is permitted. (Later: a third-party library is permitted in its own module, see "Scope".)
- `./gradlew test` passes:
  - **All 2538 OPA v1.23.0 cases pass** in approximately 3 s.
  - `OpaConformanceTest` runs all the cases with `Builtins.stdlib(Re2Engine)`, and again with
    `Builtins.stdlib(JavaRegexEngine)`. The cases in `cases/re2/` run only with RE2. The report puts `java-regex:`
    before the id of a case of the second run.
  - `RegoApiTest` passes. It has round trips with Jackson, Gson and Moshi, and a custom builtin.
  - Each run writes `modules/builtins/stdlib-impure/build/opa-report.tsv`. Each line has the format `PASS|FAIL <file#idx> <note> <detail>`.
- Debug helpers:
  - `./gradlew -q opaCase -Pnote='<regex on note>'` shows the compiled rules and the failure for each case whose note matches the regex.
  - `./gradlew -q regoEval -Pq='<query>'` evaluates a query with strict errors.
- Only `rego4k-builtins-re2` depends on re2j.
- Only `rego4k-builtins-yaml` depends on `snakeyaml-engine` (CVE surface). The parser reads `# METADATA` with the `yaml.unmarshal` builtin of the engine, so annotations need that module.
  `Rego(builtins, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))` parses the blocks as comments, with no YAML.
  Only `rego.metadata.*` and tree shaking read annotations. The compiler does not use `schemas` or `entrypoint`.
- Some builtins are partial ports by intention. They pass the suite, but they are not complete re-implementations:
  - graphql.*: The gqlparser parser, the query validation (the walker and the 27 default rules, with all errors and suggestions)
    and the schema validation (`graphql/schema/validation/`, a port of `validator/schema.go`) are complete.
    The positions of the prelude are in the errors, so `schema/Prelude.kt` holds the exact text of `prelude.graphql`.
    If an AST object has no type, for example a field without `Type`, gqlparser panics and the OPA process stops.
    rego4k does not copy this. It uses a type with an empty name.
  - json.match_schema: It implements the common keywords. gojsonschema reads the entries of `definitions`,
    `properties`, `patternProperties` and `dependencies` in the order of a Go map, and that order is random. Thus if
    two entries are not valid, OPA's error can change from run to run. rego4k examines the entries in the order of
    their keys. This difference stays (`JsonSchemaParser`).
  - strings.render_template: It implements a subset of text/template.
  - http.send: It has no TLS options and no caching options. `rego4k-builtins-http4k-send` has a replacement that copies OPA (see below).
  - rego.parse_module: It gives AST JSON for the common node types.
  - x509 output: `crypto.x509.parse_certificate_request` and the certificate builtins give all the fields of Go. Some
    errors for DER that is not valid are not Go's errors: Go's text of the field `RawAttributes` has an address, and
    cryptobyte and encoding/asn1 have different rules for rare encodings, for example tags with a high tag number.
    The verification of a certificate chain is a port of Go (`go/x509/verification/`). It does not verify an ML-DSA
    signature, because Java 21 has no ML-DSA. `crypto.x509.parse_keypair` (`cryptography/KeyPairs.kt`) ports Go's
    `tls.X509KeyPair` with its errors. If a key is in no form, Go adds the error of PKCS #8. rego4k has that text
    only for DER that is not a `pkcs8` struct and for an unknown algorithm.
- These tasks are not done:
  - The parser4k upstream branches. See the list at the end of this file.
  - The README and the docs.
  - The first release to Maven Central. The build and the workflow `release` are ready (see "Release" below). The
    owner must run the workflow by hand and publish the deployment in the Central Portal.

## The build caches
`gradle.properties` turns on the build cache and the configuration cache.
- The configuration cache keeps the task graph of each command line. A build with the same command line and the same
  build files does not configure the projects again. A new module directory makes Gradle configure the build again.
- The build cache keeps the outputs of the cacheable tasks in `~/.gradle/caches/build-cache-1`. After `clean` or a
  change of branch, a task with the same inputs takes its outputs from the cache. The worktrees of the devcontainer share it.
- A task action must not use a value or a function of a script, or `project`. Put the logic in a task class in
  `rego4k/gradle`, with declared inputs and outputs. Otherwise the configuration cache fails ("this$0 is null").
- Each check of `check` (`packageSize`, `readmes`, `packageTree`, `unusedImports`, `unusedCode`) writes an empty file
  in `build/checks` when it passes. Before, a check had no output, so it ran in each build.
- The tests declare the opa binary (`OPA_BIN` or `.bench-tools/opa`) as an input, because some tests compare rego4k
  with it. The suite of OPA is an input of the tests without its absolute path.
- The fuzz gate is cacheable. If its inputs did not change, the pre-commit hook does not run it again. With `-Pupdate`,
  it always runs.
- `pitest` is not compatible with the configuration cache, because a shard needs the compiled classes. With
  `pitest`, Gradle does not use the configuration cache.
- The tasks of Jib 3.5.5 (`:demo:jib`, `jibBuildTar`, `jibDockerBuild`) keep the project, so they are not compatible
  with the configuration cache. With one of them, Gradle does not use the configuration cache. `check` does not use them.
- The tasks of nmcp 1.6.2 are compatible with the configuration cache. The tasks that publish to the directory of nmcp
  always run.
- `benchJvm` and `wasmProbe` are `GraalJavaExec` tasks. They find the GraalVM JDK when they run, because
  `fetchBenchTools` can install it in the same build.

The times on 2026-12-02, in a worktree of the devcontainer, with a warm daemon. "Caches off" is
`--no-build-cache --no-configuration-cache`, with the task classes of this change. "Before" is `main` before this
change, without the caches. The load average was 9 to 34, because other agents used the machine at the same time.

| Build | Caches on | Caches off | Before |
|---|---|---|---|
| `clean`, then `assemble testClasses` | 1.0 s (40 tasks from the cache) | 11.6 s | |
| `assemble testClasses`, no change | 0.6 s | 1.2 s | 2.7 s (13 tasks ran) |
| `assemble testClasses`, one line changed in `core` | 1.5 s | 2.2 s | |
| `:debugger:run` until the server answers | 1.3 s | 1.2 s to 1.6 s | |
| `check fuzzGate`, no change | 1.5 s to 3.5 s | 1.8 s | 90.7 s (103 tasks ran) |

## Release
The workflow `release` (`.github/workflows/release.yml`) releases to Maven Central. See "Publishing" in
`site/content/pages/project.md` for the details. To release, do these steps:
1. In GitHub, open Actions > release > Run workflow, and choose `patch`, `minor` or `major`. The workflow increments
   the highest tag `v<major>.<minor>.<patch>`. Without a tag, it increments `0.0.0`, so the first `patch` release is `0.0.1`.
2. Wait for the workflow. It runs `check fuzzGate`. Then it builds and signs each module and the BOM with
   `-Pversion=<version>` (`:bom:nmcpZipAggregation`). It attests the build provenance of each jar, POM and module file
   in the zip. Then it uploads the same zip as one deployment, with `:bom:nmcpPublishAggregationToCentralPortal
   -x :bom:nmcpZipAggregation -x :bom:nmcpCheckAggregationFiles`. If the upload succeeds, it pushes the tag `v<version>`.
3. At https://central.sonatype.com, open "Publish". Examine the deployment, and click "Publish".
4. Change `site/content/home/release.md` and "Get started" in `README.md`: they tell that nothing is on Maven Central yet.
   Change the start of "Publishing" in `site/content/pages/project.md` and the sentence in `modules/bom/README.md` too. Do this
   only after the first release. The `0.1.0-SNAPSHOT` in `gradle.properties` stays: only the other builds use it.

The secrets of the repository are `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD` (a user token of the Portal),
`SIGNING_KEY` (the ASCII-armored PGP secret key) and `SIGNING_KEY_PASSWORD`. If a secret is missing, the job fails
before the checks. The build reads the token from the environment, and the signing key from the Gradle properties
`signingInMemoryKey` and `signingInMemoryKeyPassword`. A normal build needs none of them.

`./gradlew :bom:nmcpZipAggregation -Pversion=0.1.0` writes the deployment as `nmcp/zip/aggregation.zip` in the build
directory of the BOM, without an upload. On 2026-12-03, it held a jar, a sources jar, a Javadoc jar, a POM and a module
file for each of the 33 modules, and a POM and a module file for the BOM: 835 files. Each file had an `.asc`
signature that `gpg --verify` accepted, with a test key, and the checksums `.md5`, `.sha1` and `.sha512`. Each POM had
the group `dev.rego4k` and the version `0.1.0`.

**Provenance and reproducible jars.** "Verify a jar" in `site/content/pages/project.md` explains them to users. The
attestation gives SLSA Build Level 2, not Level 3. The workflow `reproduce` builds a tag again and compares the SHA-256
of each jar, POM and module file with Maven Central. The evidence of 2026-12-04, at `2c8cbd58` with the changes of this
work:
- Two copies of the worktree built `:bom:nmcpZipAggregation -Pversion=0.0.1 --no-build-cache`. The copies had
  different paths and different umasks (022 and 077), and fresh build directories. The two zips held 688 files each,
  and the SHA-256 of each file was the same. The 688 files are 172 jars, POMs and module files, with their `.md5`,
  `.sha1` and `.sha512` files. The 172 files are 3 jars, a POM and a module file for each of the 34 modules, and a POM
  and a module file for the BOM.
- The globs of the attest step matched the same 172 files in the extracted zip.
- A fake Portal on `localhost` (`baseUrl` in a copy) got the upload of the command of the release. Gradle did not
  build or write the zip again, and the upload body held the bytes of the zip.

## Commands
The `justfile` at the root holds the commands that we use most: `just demo`, `just demo-image`, `just demo-debugger`, `just server
<bundle> [port]`, `just lsp`, `just cli`, `just test-rego <path>`, `just site`, `just check`, `just fuzz`, `just soak [hours]`, `just lock` and `just bench`. Each recipe runs `./gradlew` from the root.
They need no `OPA_BIN`: `just fuzz` runs `fetchOpa`, which downloads opa for the platform into `.bench-tools`. The user
runs them on the Mac host, so a recipe must not use a path of the devcontainer. If `DEVCONTAINER` is `true`, the
variable `builds` of the `justfile` is the build directory of the devcontainer.

## Dependency locks and checksums
Each project has a `gradle.lockfile` for its configurations and a `buildscript-gradle.lockfile` for the plugins of its
build file. The lock mode is `STRICT`: if a configuration has no lock state, its resolution fails. `settings.gradle.kts`
and `gradle/plugins/settings.gradle.kts` turn on the locks for each project. To change the version of a dependency:
1. Change the version in `gradle/libs.versions.toml`.
2. Run `just lock`. It writes all the lock files again, also in `gradle/plugins`, and `gradle/verification-metadata.xml`.
   It takes 2 to 5 minutes, because it uses an empty Gradle home and downloads all the dependencies again.
3. Examine the changes with `git diff`. Then commit them with the change of `libs.versions.toml`.

The lock of a version is a `strictly` constraint. If you increase a version and do not run `just lock`, the build fails
with "Cannot find a version of ... that satisfies the version constraints" and "Dependency version enforced by
Dependency Locking". If you decrease a version and do not run `just lock`, the build uses the locked version. A new
dependency or a new configuration also needs `just lock`.

`gradle/verification-metadata.xml` holds the SHA-256 of each file that Gradle downloads: the dependencies, the plugins and
the POMs. If a file has another checksum or no checksum, the build fails with "Dependency verification failed". Gradle does not check the
sources and the Javadoc for an IDE.
- A build with a full cache does not read the parent POMs again, so it writes no checksum for them. Thus `just lock`
  uses an empty Gradle home. With a full cache, 52 lines were missing in the file.
- JavaFX has one jar for each platform. The configuration `javafxOfAllPlatforms` of the debugger holds them all, so
  the file is correct on Linux and on macOS.
- An IDE reads the `.module` and `.pom` files of `org.apache.groovy` to find the sources of Gradle's Groovy. The file
  trusts those metadata files, and still checks any Groovy jar.

Some resolutions have no lock:
- The classpaths of the two settings scripts. They are empty, because the settings scripts apply no plugin. Gradle
  9.9.3 cannot lock them: the lock state of the version catalog replaces their lock state in `settings-gradle.lockfile`.
- The detached configurations. Gradle cannot lock them. The Kotlin plugin makes some that hold only files of the build.
  `kotlin-dsl` resolves its plugin marker in one, and `gradle/plugins/buildscript-gradle.lockfile` locks the same
  marker. The PIT plugin copies `testImplementation` to find the version of `junit-platform-launcher`, and the locked
  configuration `pitest` holds that version.

## Layout
`settings.gradle.kts` finds the Gradle modules. Each directory that has a `build.gradle.kts` is a module. The module has the name of the directory.
- A convention plugin in `gradle/plugins` holds all the configuration that two or more modules share. Thus most module
  build files hold only dependencies.
- Configuration that only one module needs is in the `build.gradle.kts` of that module, for example the tasks of
  `verification/benchmark` and `verification/fuzz`.
- The convention plugins are `library`, `published` and `page-files` (the JavaScript and the CSS next to the Kotlin code
  of a module go to its classpath: `rego4k-server-core` and `rego4k-server-debugger`).
- `library` applies `published` to each module in `modules`: the Maven publication, the POM and the signing. The
  module `modules/bom` (`bom`) is the BOM, with a constraint for each module in `modules`. See "Publishing" in `site/content/pages/project.md`.
- `published` also applies the plugin `com.gradleup.nmcp` (nmcp 1.6.2). The BOM applies `com.gradleup.nmcp.aggregation`
  by its ID, because a plugin from the classpath of `published` has no version for a `plugins` block. See "Release".
- `gradle/libs.versions.toml` holds the versions.
- The task classes are in `gradle/plugins/src/main/kotlin/rego4k/gradle`: `checks`, `conformance`, `bench`, `fuzz`,
  `signer` and `publishing`. `arguments` holds `DirectoryArgument`, which gives a test or an application an input
  directory in a system property. A module build file can use them, because it applies `library` or `published` from the
  same build. A script only registers and configures the tasks.

The modules are:
- `modules/core` (`rego4k-core`): Values, AST, parser, compiler, evaluator, `Rego`, and JSON encoding (`rego4k.encodings`). It has no dependency on http4k or snakeyaml.
  - **This module has no builtins.** Even `==` and `+` are builtins. You give the builtins to `Rego` as a `Builtins` value, for example `Builtins.Pure.stdlib(Re2Engine) + Builtin.Pure(...)`.
  - `Builtins.Pure`, `Builtins.Provided` and `Builtins.Impure` are empty objects that name the kinds of builtins.
    Other modules add sets of builtins to them as extensions, for example `Builtins.Provided.stdlib`.
  - Each builtin is `Builtin.Pure`, `Builtin.Provided` or `Builtin.Impure` (see "A builtin is pure, provided or impure"
    in `site/content/pages/builtins.md`). The contexts are in `builtins/contexts/`:
    - A pure builtin gets a `PureBuiltinContext`: only `call` for pure builtins.
    - A provided builtin gets a `ProvidedBuiltinContext`: `time`, `zoneData` (`ZoneData`, the tz database of the JVM),
      `localZone` and `runtime`, and `call` for pure and provided builtins. Each getter records the value in the record
      of the query (`ProvidedValues`). `localZone` also records the version of the zone data.
    - An impure builtin gets a `BuiltinContext`, the subtype with the memo and the location of the call.
  - A builtin can have a `description`. Each builtin of rego4k has the description of OPA, or none if OPA has none.
    The evaluator does not use it. The hover of `rego4k-server-lsp` shows it. `BuiltinDescriptionsTest` in
    `rego4k-builtins-stdlib-impure` compares the descriptions with `opa capabilities --current`.
  - `Rego` is an interface. `Rego(builtins, parser, compiler, evaluator, cache, clock, localZone, runtime, pure)` gives
    `RegoEngine`, with the parts by constructor injection: `Parser()`, `Compiler(types, generative)`, `Evaluator()` and
    `RegoCache.NONE` by default. Each part is an interface with a default from `Companion.invoke` (AGENTS.md, rule 7).
    The `TypeChecker` of the compiler is volatile (`@Rego4kVolatile`, package `optins`). `ReplaceablePartsTest` (in
    `rego4k-builtins-stdlib-pure`) runs the example of "Hackable, composable, pluggable" (`site/content/pages/why.md`), and decorates a `Rego` and an `Evaluator`.
    The interface calls do not cost measurable time. An A/B on 2026-12-03 (`benchJvmHotspot`, each third case, 757
    cases, runs B, A, B, A one after the other, at a load of 1 to 4) gave a geometric mean of B/A of 0.933, 0.998, 0.961
    and 1.028. The two runs of A differed by 2.9%, and the two runs of B by 7.0%.
  - `Rego` has the providers: `clock` (an `InstantSource`: `java.time.Clock` would add a zone, and `localZone` gives it), `localZone` (default: the zone of the JVM) and
    `runtime` (default: an empty object). The time zone data is `ZoneData`, the data of the JVM. Its version is
    `ZoneRulesProvider.getVersions("UTC").lastKey()`. A `Rego` cannot replace it, because the JVM supplies the rules.
    With `pure = true`, `Rego` rejects each impure builtin and accepts the provided builtins.
  - `Builtins` rejects a builtin whose `calls` name an impure builtin, and a pure builtin whose `calls` name a provided builtin.
  - The evaluator records for each query whether it called an impure builtin (`QueryState.calledImpureBuiltin`, set
    in `callBuiltin`). `Prepared.result(input, data, strict, timestamp, localZone, runtime)` gives a `QueryResult` with
    the solutions, the provided values that the query read (`provided`) and this flag. A call that a `with` replaces
    does not count.
  - The evaluator itself handles only `=`, `:=` and `print`.
    `Prepared.result(printHook = ...)` gets the output of `print` as OPA's print hook gets it (`PrintHook`). By
    default, the hook is `PrintHook.NONE`, and the evaluator does not make the messages.
  - `Rego` adds the builtins `rego.metadata.chain` and `rego.metadata.rule`. In a rule, the compiler replaces their calls
    with the metadata of the rule. In a query, a call gives an error of the builtin, as in OPA.
  - `RegoCache` is an interface (`caches/`). `Rego(..., cache = RegoCache(maxBytes, maxEntries, clock))` keeps compiled
    policies in an `LruCache` (`caches/lru/`). By default, a `Rego` has `RegoCache.NONE`, which keeps nothing and does not
    hash the modules (the key is a function). `RegoCache.global` is an opt-in cache for the JVM. The key (`PolicyKey`) is a SHA-256 hash of the modules
    (`CanonicalForm`), the parser and the compiler. Two `RegoParser`s are equal if they have the same `MetadataBlocks`
    and call the same `Builtin` objects: `yaml.unmarshal` and the builtins that it calls. Two `RegoCompiler`s are equal
    if their builtins have the same signatures and kinds, and their type checkers are equal. A cache gives a `CachedPolicy`:
    the `CompiledPolicy` and its `RuleIndexes`. An `LruCache` keeps an entry for each policy, with its estimated size and its last use. Each `Rego` wraps it in its own `Policy`,
    so it evaluates with its own builtins. If a limit is exceeded, the cache evicts the policy with the earliest last
    use. `Prepared.result` (through `CachedPolicy.used`) and a compile that gives the policy are uses. A `TreeMap` of `Use`s (the time, then the number
    of the use) keeps the order under the lock, so an eviction takes O(log n) time.
    - The size estimate is 1000 bytes and 230 bytes for each node of the compiled rules (`PolicySizes.kt`).
      `OpaPolicySizeTest` (stdlib-impure) compares it with JOL on the conformance suite.
    - `OpaConformanceTest.cached` runs each case two times with a cache of 4 entries.
    - The debugger is the first user: it compiles the same modules on each request.
    - `Bundle.compile` checks the roots of the manifest against `CompiledPolicy.packages`, so a hit does not parse.
      If the compile fails, it parses and checks each module, so the errors are in the order of the modules.
- `modules/builtins/stdlib-pure` (`rego4k-builtins-stdlib-pure`): The pure builtins of the OPA standard library, in `Builtins.Pure.stdlib(regex)`.
  - `Builtins.Pure.stdlib(regex)` is an extension function of the kind `Builtins.Pure` (core) in `Stdlib.kt`. To use
    it, `import rego4k.stdlib.stdlib`.
  - `Builtins.Pure.stdlib(regex)` needs a `RegexEngine`, so that each application chooses its regex engine explicitly (owner's
    decision). `Re2Engine` gives OPA's regex behaviour. `JavaRegexEngine` differs from OPA.
  - The builtins that read the clock (`clockBuiltins` in `ClockBuiltins.kt`: `time.now_ns`, the 7 time builtins that
    read a zone, `io.jwt.decode_verify` and the 2 x509 verifications) get a `time.Clock`: the time of the query and the
    zones. `Builtins.Pure.stdlib(regex)` gives them `FixedClock`: no time of the query, and only UTC and the fixed offsets of a
    timestamp text (`go/zoneinfo/FixedTimeZones.kt`). The pure JWT builtins do not sign with `ES*` and `PS*`.
  - `PackageDependenciesTest` fails if the module uses `Builtin.Provided` or `Builtin.Impure`.
  - It uses only the public API of core. It has no privileged access. Thus a user builtin can do all the things that a standard builtin can do.
  - Its public API outside `Stdlib.kt` is small. `rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure`, `rego4k-builtins-re2` and `rego4k-builtins-http4k-send` use it:
    - `regex.RegexEngine`: the engine of the regex builtins (re2).
    - `http.validateHttpRequestOperand`: the check of the request object, which `providers.aws.sign_req` also uses.
    - `http.requestMethod`, `http.RequestUrl` and `http.InvalidRequestException`: the method of `http.send` (OPA's upper
      case and Go's check of a token), the URL (`GoUrl`), the URL that Go's client sends, and the errors of Go's client
      before a connection. Both `http.send` builtins use them.
    - `go.net.parseIp` and `go.net.ipString`: Go's IP addresses, for `net.lookup_ip_addr`.
    - `clockBuiltins`, `time.Clock`, `time.ClockBuiltin` and `go.zoneinfo.TimeZones`: the builtins that read the clock.
      `Builtins.Pure.stdlib(regex)` makes them with `FixedClock`, as pure builtins.
    - `tokens.jwtSigningBuiltins`: the 2 builtins that sign a JWT. `Builtins.Pure.stdlib(regex)` makes them without the `ES*` and
      `PS*` signatures, as pure builtins.
    - The clock builtins and the JWT builtins take a function that makes the builtin (`Builtin.Pure`,
      `Builtin.Provided` or `Builtin.Impure`). Thus the code of these builtins is in one place, and stdlib has only
      pure builtins.
    - `http.send` reads a text `timeout` with the builtin `time.parse_duration_ns` (`PureBuiltinContext.call`), so
      `go/time` stays internal.
- `modules/builtins/stdlib-provided` (`rego4k-builtins-stdlib-provided`): The provided builtins of the OPA standard
  library, in `Builtins.Provided.stdlib`. It depends on `rego4k-builtins-stdlib-pure` (`api`).
  - `Builtins.Provided.stdlib` is an extension property of the kind `Builtins.Provided` in `Provided.kt`. To use it, `import rego4k.provided.stdlib`.
  - `Builtins.Provided.stdlib` holds the clock builtins of stdlib with `ProvidedClock` (the time and the zones of the
    `ProvidedBuiltinContext`), and `opa.runtime` (the `runtime` of `Rego`).
  - `go/zoneinfo/` holds the time zone data: `TimeZoneData.kt` (Go's `time.LoadLocation`, a class over the context),
    `ZoneFiles.kt` (the TZif files of the host), `Tzif.kt` (Go's `LoadLocationFromTZData`) and
    `ZoneAbbreviations.kt`. `ZoneAbbreviations` reads the zone abbreviations from the TZif files of the system, as Go
    does. Java's names are not Go's names, for example `BRT` and `-03` for `America/Sao_Paulo`.
    - As in Go, a valid file of the host comes first. Then the zones of the JVM (`ZoneData`) stand for the data in
      OPA's binary. An error of the host files ("is a directory", "malformed time zone information") has Go's text.
    - `ZoneId.of` also reads names that Go does not know, for example `+02:00`, `GMT+2`, `Z` and `SystemV/AST4`.
      `TimeZoneData` uses only the zones of `ZoneData.ids`, without `SystemV/`.
    - rego4k does not know the zone `Factory`, because the JVM does not have it. The host can have its file.
    - The local zone of `Rego` is the local zone of Go (`TZ`): `"Local"`, and the zone abbreviations of `time.parse_ns`
      (Go's `Location.lookupName`). `LocalZoneTest` compares them with OPA in 4 zones.
    - The recorded version of the zone data covers the rules of the JVM, not the TZif files of the host.
  - `PackageDependenciesTest` fails if the module uses `Builtin.Pure` or `Builtin.Impure`.
  - `QueryTimestampTest` tests the time of a query and its record. `PureTimeTest` compares the pure time builtins of
    stdlib with OPA in 5 time zones of the host (`TZ`).
- `modules/builtins/stdlib-impure` (`rego4k-builtins-stdlib-impure`): The impure builtins of the OPA standard library, in `Builtins.Impure.stdlib`.
  It depends on `rego4k-builtins-stdlib-pure` (`api`).
  - `Builtins.Impure.stdlib` is an extension property of the kind `Builtins.Impure` in `Impure.kt`. To use it, `import rego4k.impure.stdlib`.
  - `Builtins.Impure.stdlib` holds `rand.intn`, `uuid.rfc4122`, `http.send` (with `java.net.http`) and `net.lookup_ip_addr`.
    It also replaces the 2 builtins that sign a JWT.
  - The packages have the names of the categories, as in stdlib.
  - `PackageDependenciesTest` fails if the module uses `Builtin.Pure` or `Builtin.Provided`, and it lists the packages of stdlib that the module uses.
  - This module holds the conformance tests (`OpaConformanceTest`, `cases/`), the tracer tests, the parser mutations,
    `ShakenBuiltinsConformanceTest` and the tests of the kinds (package `rego4k.kinds`), because its tests have the
    full library (they depend on `rego4k-builtins-stdlib-provided`). `BuiltinKindsTest` checks the provided and the
    impure builtins against the lists in `site/content/pages/builtins.md`, and the pure examples.
  - `AdversarialOperandsTest` calls each builtin with the operands of `operands/operands.txt`, also of the wrong
    type. A builtin must give a value, be undefined, or give a builtin error. An exception that escapes it fails the
    test. `numbers.range`, `numbers.range_step` and `net.cidr_expand` are not in the test: as in OPA, a large operand
    uses all the memory.
- `modules/http4k-json` (`rego4k-http4k-json`): `Json<NODE>.toValue(node)` and `Json<NODE>.fromValue(value)`, for the
  documents of an application that uses an http4k `Json`. It holds the Jackson, Gson, Moshi and Kondor round-trip tests.
- `modules/builtins/http4k-send` (`rego4k-builtins-http4k-send`): `Builtins.httpSend(handler)` (`HttpSend.kt`,
  package `rego4k.httpsend`) is an `http.send` that sends each request to an http4k `HttpHandler`.
  Add it after `Builtins.Impure.stdlib`. It copies OPA: the request object, the checks and messages, the response object,
  the decode of the body, `raise_error: false`, the redirects, the retries and the cache of a query. The handler has the
  TLS configuration and the time-outs. The module README lists the differences from OPA.
  - `exchanges/` holds the steps of the builtin, and `go/` holds the ports of Go that it needs (`strconv`, `time.ParseDuration`,
    `mime.ParseMediaType`, the canonical header names and `%q`).
  - The module depends on `rego4k-builtins-stdlib-pure` for `http.RequestUrl`, the port of Go's `url.Parse`. The handler gets
    the URL that Go sends, without the user and the fragment. An IPv6 address is in brackets.
  - An http4k `Method` is an enum, and a `Request` cannot carry another method. Thus a method that Go sends but http4k
    does not have, for example `PROPFIND`, is a network error (`http4k has no method "PROPFIND"`). The error comes where
    Go sends the request, after all the checks of OPA and Go. The `java.net.http` version of `Builtins.Impure.stdlib` sends
    each token except `CONNECT`.
  - OPA puts the location of the call in some errors with `raise_error: false`. `BuiltinContext.location` gives it.
  - `http-send.yaml` holds the cases with OPA's results. `HttpSendOpaTest` compares them with OPA on a local server (it
    needs `OPA_BIN` or `.bench-tools/opa`). `HttpSendTest` compares them with rego4k and an in-memory handler.
- `modules/builtins/yaml` (`rego4k-builtins-yaml`): `Builtins.yaml` (`yaml.unmarshal`, `yaml.marshal`, `yaml.is_valid`), with snakeyaml.
  - Other code uses `yaml.unmarshal` through `PureBuiltinContext.call` if the engine has it: the parser for `# METADATA`
    (without it, a block is a parse error, unless `MetadataBlocks.COMMENTS`), and `http.send` for YAML responses (without it, no decode).
    `rego.parse_module` does not read annotations, so it does not call `yaml.unmarshal`.
- `modules/builtins/stdlib` (`rego4k-builtins-stdlib`): `Builtins.stdlib(regex)` in `Stdlib.kt` (package
  `rego4k.full`): the pure, provided, impure and `yaml.*` builtins. It has `api` dependencies on the modules of these
  sets. The conformance tests, the fuzz tests and the bench use `Builtins.stdlib(Re2Engine)`.
- `modules/builtins/re2` (`rego4k-builtins-re2`): `Re2Engine`, the regex engine of OPA, with re2j (RE2).
  - `JavaRegexEngine` uses `java.util.regex`. Its syntax, its semantics and its running time are not Go's. With
    `Builtins.Pure.stdlib(Re2Engine)`, the regex builtins behave as in OPA.
  - `Re2Engine.kt` is the engine. `GoParserLimits.kt` applies the limits of Go's parser, which re2j does not have.
    Without them, a short pattern can use all the memory or overflow the stack.
  - The remaining differences from OPA are in its README.
- `modules/bundles/core` (`rego4k-bundles-core`): OPA bundles. `Bundle` holds the original text of the files of a bundle, with a type
  for each kind of file: `modules` (`RegoFileName` to `RegoFile`), `dataFiles` (`DataFileName` to a list of `DataFile`s), `manifest`
  and `wasmModules` (the bytes of each `policy.wasm`, by its path in the archive). As in OPA, a path can have two wasm modules.
  - `BundleArchive` gives each path as OPA's loader gives it: the name of the tar entry, or `/` and the path in a directory.
    `Bundle.of` removes `./` and `/` at the start of the path of a module or a data file. It keeps the path of a wasm module,
    because OPA compares it with the `module` of each `wasm` entry of the manifest. rego4k does not run wasm modules.
  - A tar archive can have two entries with the same path. As OPA does, `Bundle.data` merges two data files at one path.
    Two modules at one path cause a `BundleException`, as in `opa build`. `opa eval` keeps the last module, but then the
    other module has no effect, and no message tells the user.
  - The packages are layers, from the bottom up: `errors` (`BundleException`), `archives` (`Tar.kt`, a small ustar
    reader and writer), `files` (the kinds of file), `bundles` (`Bundle`), and `shaking` (tree shaking) and `hashing` at the top.
  - `Bundle.read` reads a `.tar.gz` or a directory.
  - `Bundle.write` writes a `.tar.gz`. The same bundle always gives the same bytes.
  - It does not support v0 Rego or delta bundles (see `site/content/pages/gaps.md`). These cause a `BundleException`.
  - `Bundle.read` rejects a signed bundle. `rego4k-bundles-signing` verifies it.
- `modules/signing/utils` (`rego4k-signing-utils`): the cryptography that bundle signing and decision signing share: `Jws`,
  `SignatureAlgorithm` (the 13 algorithms of OPA), `Pem` (the PEM keys), `CanonicalJson` and `SigningException`. It uses
  only the values and the JSON text of core, and the JDK.
- `modules/signing/verifier` (`rego4k-signing-verifier`) and `modules/signing/signer`
  (`rego4k-signing-signer`): signed decisions. `Signing` (signer) wraps `Rego`, `SigningKey` and default
  `SigningSettings`, and `Signing.decision` gives a `DecisionSigner` for each bundle (with an optional lambda to
  change the settings). `DecisionSigner` evaluates a `Query` (`Entrypoint` or `Text`) of a bundle and signs the
  `Decision`. `DecisionVerifier.verify` (verifier) checks the signature.
  `InputSigner` (signer) signs the input of an upstream system. A `Decision` can hold the `SignedInput`, and
  `DecisionVerifier(trust, upstreams)` checks it too (`rego4k.signing.verifier.inputs`).
  `Decision.reproduce` (signer) evaluates the query again with the provided values of the decision (`Prepared.result`)
  and compares the output and the provided values. It refuses a decision that read another version of the zone data.
  - The verifier has no engine, bundles, builtins or http4k, so that a system that receives decisions gets little
    code. Its tests use the signer. The packages start with `rego4k.signing`. See `modules/signing/README.md`.
  - The format is an in-toto Statement v1 (`statements/`) in a DSSE envelope (`envelopes/`). The subject is the input.
    The predicate type is `https://rego4k.dev/decision/v2`, on the domain of the project, so that it does not change
    when the repository moves. The site serves a description of the format at that URL (`/decision/v2/`). A verifier
    rejects the statements of another version, and v1 is removed. The README compares it with a JWS.
  - The input and the data are hashed with `CanonicalJson`. The policy is `Bundle.hash(RevisionHashTreatment.INCLUDED)`.
    `policy.source.sha256` is the SHA-256 of the `.rego` files and the `.manifest` (`PolicySource`), because
    `Bundle.hash` also covers the data files and the examples.
  - A decision can include the values of the input, the data and the policy source (`rego4k.signing.verifier.inclusions`:
    `Inclusion`, `IncludedValues`, `PolicySource`). `DecisionSigner.sign(..., include)` sets them. `Decision.of` checks
    each value against its SHA-256. `Decision.reproduce(bundle?, rego, input?, data?)` uses an included value for a
    null item. `CosignTest` (cosign v2.5.3) verifies a decision with values: cosign does not read the predicate.
  - An ECDSA signature has the DER form (`SignatureEncoding.DER`), as cosign uses. Bundles use the JWS form.
  - The task `writeVersion` writes the version of the build into `REGO4K_VERSION` (a generated source file).
  - `CosignTest` runs only if `COSIGN_BIN` names a cosign v2 binary. cosign v3 reads only Sigstore bundles. cosign
    v2.5.3 verified the RS256, ES256 and EdDSA decisions, and rejected an other input.
  - Each signature of the envelope holds the certificate chain of its key in the field `x5c` (the form of the JWS
    header). `Trust.Authorities` checks the chain with the PKIX `CertPathBuilder` of the JDK at the timestamp of the
    decision, and the key usage of the leaf (`digitalSignature`, and `codeSigning` if it has an extended key usage).
    `Trust.Keys` finds a key by `keyid`. `SigningKey` holds the key, the key ID and the chain.
  - The test certificates are next to `CertificateChainTest`, with `make-certificates.sh` (openssl 3.5). They have
    fixed dates: the leaf is valid from 2026 to 2036. The tests use fixed timestamps.
  - cosign v2.5.3 verifies a decision with `--certificate` and `--certificate-chain`, and ignores `x5c`.
  - A decision can name the `Principal` (an issuer and a subject) that sent the input. It is in the predicate as
    `principal`. The signer gets it from the application, and does not examine it.
  - A decision can name its bundle (`BundleName`, in `rego4k.signing.verifier.bundles`): `"policy": {"sha256": ..., "bundle":
    "billing"}`. `Signing.decision(bundle, bundleName)` sets it. The key is optional, so the predicate keeps its version.
  - Not done: the Sigstore bundle format of cosign v3, and a timestamp from a third party.
- `modules/server`: the decision server, a group of modules. Its README tells how to choose the modules.
- `modules/server/core` (`rego4k-server-core`): the base, with no routes.
  - A `DecisionServer(authentication, modules)` has a list of `ServerModule`s: a name, contract routes, and a filter
    before the contract. All the routes are in one http4k contract, behind the authentication filter, with one
    `GET /openapi.json`. A filter in front of a `RoutingHttpHandler` runs only after the routing matched, so the
    contract has the type `HttpHandler` there.
  - `HostedBundles(rego, default, others)` holds the named bundles. The default bundle (`HostedBundles.DEFAULT`,
    `default`) has OPA's paths. Each bundle has the same API below `/bundles/{name}` (a `BundleName`), so an OPA client
    with that base URL works. `reload(name)` reads a bundle again, and a bundle that fails keeps its policy.
    `HostedPolicy` is the compiled policy and the data of one load of a bundle.
  - The plumbing of OPA's REST API (`api`): typed lenses, the request bodies, the descriptions of the errors. Kondor
    writes the OpenAPI description and the error body (`api/errors/ErrorBody.kt`, a `JAny` converter).
  - The bodies with a Rego document stay `Value`s. The lenses read and write them with `JsonReader.parseFirst` and
    `JsonWriter` of core, as OPA does with Go's `json.Decoder`. Kondor's parser has other errors, and it rejects the
    text after the first value, which OPA ignores.
  - A body lens throws OPA's `ApiError`. The `ErrorResponseRenderer` of the contract (`ApiErrors`) gives the response of
    that error, so a malformed body gets OPA's status, code and message, not the error of the contract.
  - A contract route matches a fixed number of path segments. Thus the filter `DocumentPaths.joined(routes)` of a
    module joins the path of a document into one segment (`authz%2Fallow`) before the contract.
  - `Mount(prefix, handler)` serves a handler below a path of a host application (`route` for the host's `routes`).
- `modules/server/policies` (`rego4k-server-policies`): `OpaApi.module(bundles)` (module `policies`) serves
  `GET /health`, `GET /bundles`, the Data API and the Query API (`GET` and `POST`), and the Policy API (read only:
  a write gets OPA's 400 "all paths owned by bundle"). It reads `pretty`, `metrics`, `instrument`, `provenance`,
  `strict-builtin-errors` and `explain`. `Explanations` writes the trace in OPA's form: lines of text with `pretty`,
  else JSON objects with the AST of each node (`AstJson`, now in `rego4k.ast.encodings` of core). The Data API evaluates
  `__output__ = data.x`, and the explanation shows it as OPA's `data.x = _`.
  - The contract tests (`contracts/`): each case of `DataApiContract`, `QueryApiContract`, `CompileApiContract` and
    `PolicyApiContract` (in `contracts/apis/`) states OPA's response to a
    request on the bundle of the tests (the status, the body, and for an error the code, the message and the distinct
    codes of the errors of Rego). `Rego4kContractTest` runs them against rego4k in the process, and `OpaContractTest`
    against `opa run --server -b default` through OkHttp. It runs only with `OPA_BIN`.
  - `OpenApiCompatibilityTest` (`openapi/`) compares `/openapi.json` with OPA's community OpenAPI description
    (`opa-openapi.yaml`, OPA 0.28.0): the operations, the parameters and the response codes. `OpaDifferences.kt` lists
    each difference with its reason.
  - A request with an other method on a route gets 404, as from any contract.
  - The contract cases of `explain` compare the lines of the text with the vars of the compilers renamed, and for the
    JSON form the operation, the ids, the type and the message of each event.
  - Not done: the `ast` of the Policy API, the writes of data, YAML bodies, and signed decisions of the Query API.
    Decision logs are out of scope.
  - `HostedBundles.reloadEvery(period, scheduler, failed)` reloads each bundle on an interval.
- `modules/server/signing` (`rego4k-server-signing`): `SignedDecisions.module(bundles, signingKey, dangerouslySignImpureDecisions,
  signedInputs, inclusions)` (module `signing`) serves `POST /v1/signed/data/{path}` (the DSSE envelope), also below
  `/bundles/{name}`.
  - `Inclusions(allowInputInAttestations, dangerouslyAllowPolicyInAttestations, dangerouslyAllowDataInAttestations,
    default)` says which values a decision can include. The query parameter `include` (for example `input,policy`)
    selects within them, and a request for more gets 400 `invalid_parameter`. By default, a decision has only hashes.
    `rego4k run --server` has the same options as flags, and `--include-in-attestations` for the default.
  - The authentication filter sets `SignedDecisions.principal` (a `RequestKey`). The module does not sign an impure
    decision unless `dangerouslySignImpureDecisions` is true. It signs a decision that read only pure and provided builtins.
  - `Signers` keeps one `DecisionSigner` for each bundle, for the policy that `HostedBundles` gives now.
- `modules/server/debugger` (`rego4k-server-debugger`) also holds `DebuggerModule.module(bundles, path)` (module
  `debugger`): the debugger below a path, with the `Rego` of the hosted bundles and `ServerCatalog` as its catalog.
  The page sends each action to a relative path (`api/edit`), so the URL of the page must end with `/`.
  `DatastarWebDriver` does not resolve a relative URL, so `DebuggerModuleTest` resolves it as a browser does.
  - A host application gives the debugger its `BundleCatalog`, a `PageFrame` (its page around the debugger: the
    frame calls `head` and `content` of `PageElements`), and a path with `Mount`. The signals are on a `div` in the
    content, and each action patches only elements inside it. `HostApplicationTest` tests this below a deep prefix.
    `PageElements.title` names the page (`Debugger`), so one `PageFrame` of a host can hold the debugger and the tree shaking page.
  - `CodeLine` has `deleted` and `added`, and `FileRow` has `removed`. `sources.css` strikes through and mutes a deleted line and
    a removed file, and colours an added line green. The tree shaking page uses them.
- `modules/server/shaking` (`rego4k-server-shaking`): `TreeShaking.module(bundles, path, frame)` (module `shaking`).
  - `GET /v1/shaking?entrypoint=...` and `GET /bundles/{name}/v1/shaking?entrypoint=...` (package `api`) give
    `Bundle.shakeDryRun` as JSON (`DryRunBody`, Kondor). `entrypoint` can occur more than one time. An unknown bundle gives
    404, and no entrypoint or a `BundleException` of `Bundle.shake` gives 400 `invalid_parameter`. The routes are in the
    contract of the server, so `/openapi.json` and the page of `ApiDocs` show them. `OpenApiApprovalTest` approves them.
  - The page below `/shaking/` (package `pages`, `ShakingPage`) uses the explorer, the code view, `sources.css` and the
    `PageFrame` of the debugger. Its signals are the bundle, the list of the entrypoints, the text of the input of a new
    entrypoint, the index of the file and the view (`dry-run` or `shaken`). Each entrypoint is a chip with a remove
    button (`EntrypointField.kt`). To add or remove one replaces only the element `entrypoint-field`, without a shake. A
    duplicate changes nothing, and an empty list disables **Shake**. Each other action shakes again, and the response
    replaces the element `shaking`. The panel **Kept rules** shows the entrypoints that keep each rule of the file
    (`Bundle.keptRules`), and **Link to this view** has `entrypoint` one time for each entrypoint.
  - The name is the name of the package `rego4k.bundles.shaking`. It is not in the debugger, because it does not step
    through a policy, and an application can have one without the other.
- `rego4k run --server` (`modules/cli/server`) is the only command line of the decision server. Its flags of rego4k
  turn on the modules `docs`, `signing`, `debugger` and `shaking`. `just server` runs it. No module assembles all the
  modules: an application chooses its modules by its dependencies.
- `demo` (`:demo`, at the top of the repository, not published): the server with all its modules, 6 bundles and pages
  to try them. See its README. `./gradlew :demo:run` starts it on http://localhost:8181. It is outside `modules`,
  because it is an application, not a library: the build does not publish it, the BOM does not name it, and the
  package tree of `modules/README.md` does not list it.
  - The built-in bundles are directories in `bundles/` next to `DemoBundles.kt`, in the layout of a directory of the
    user (`DemoDirectory`): `bundles/<bundle>/rego/` (an OPA bundle directory with the `.manifest`),
    `bundles/<bundle>/examples/<example>.json` and `bundles/<bundle>/README.md`. The README gives the title and the
    description, and `metadata.decision` of the manifest gives the path of the decision. The examples have sorted
    keys, because the debugger shows an input with sorted keys.
  - `demo <dir>` (`just demo <dir>`) shows the bundles of `<dir>/bundles/` instead. The debugger saves the files
    (`DemoCatalog`, a `WritableCatalog`), the pages make new bundles and examples, and `DirectoryWatch` reloads a
    bundle that another editor changed. With a directory, the demo listens only on `localhost`, unless `--host` says
    otherwise. See "Your own bundles" in the README of the demo.
  - `DemoFiles` gives the directory of the files that the demo reads, from the system property `rego4k.demo.files`.
    The task `demoFiles` writes it: the files of `src/main/kotlin/rego4k/demo` and, in `design-system/`, the tokens,
    the assets and the fonts of `site/content/design-system`. `run` and the tests read it in the build directory. The
    distribution holds it in `files/`, and the image holds it in `/app/files`. The Jib plugin makes the image for the container stack of Heroku, without
    Docker. `just demo-image` builds it. The demo takes its port from `--port`, then from `PORT`. See "The image"
    in the README of the demo.
  - The owner set up the app on Heroku. The workflow `demo` deploys it. The devcontainer has no Docker and cannot
    reach a container registry. There, the layers of the image ran with a local JRE, and Jib pushed to a local test
    registry.
  - The pages ask the `DecisionServer` in the same process. `DebuggerModule.module(bundles, path, frame)` and
    `TreeShaking.module(bundles, path, frame)` put the debugger and the tree shaking page in the navigation of the demo,
    with one `PAGE_FRAME`. The page of each policy links to the tree shaking page, with its decision as the entrypoint.
    The bundle `orders` has a shared library of which the decision uses a few rules, so tree shaking shows an effect.
    The bundle `platform` has four decisions and five shared libraries. The tree shaking page opens on it with two
    entrypoints, `api/authz/decision` and `deployments/approval/decision` (`DemoBundles.firstToShake` and
    `firstEntrypoints`), so its first view deletes 252 of 408 lines and removes 10 of 18 files. The two share `has_role`.
    `DemoTest` drives all of it with `DatastarWebDriver`.
  - The unsigned and the signed decisions have a page each: `/decisions` and `/signed-decisions` (2026-12-05). A choice at
    the top of the page moves between them, with the same bundle and the same example. `DecisionKind` in
    `pages/decisions/` gives the paths of both. The home page of the site links to `/signed-decisions`, so keep that URL.
  - The demo has the look of the site (2026-12-03). `demo.css` uses only the tokens, and it maps the custom properties
    of the debugger (`--bg`, `--panel`, `--tok-keyword`, `--mono` and so on) to the tokens on the `body`. Code is on
    the green block. `BrowserTest` checks each page at 390 and 1440 px in both themes, and `./gradlew :demo:shots`
    saves the screenshots to `.scratch/demo-shots/`. See "The look" in the README of the demo. `BrowserTest` sends
    more than 300 requests in 10 s, so its demo has no limits. The static files of the demo never go through the limits:
    the rate limit once rejected a script of a web component with 429, and `<theme-switch>` did not start (2026-12-04).
  - On a phone (2026-12-05): at 900 px and less, the parts of each IDE stack, and the page scrolls. The navigation is a menu.
    `PhoneTest` uses the pages at 390 x 750 px. The link **Debugger** goes to `/debug`, which opens the first bundle with its
    first example, at each width, because the server does not know the width of the window.
  - On 2026-12-03, the WebKit of JavaFX in the devcontainer drew no glyph for the characters U+0070 to U+007F (`p` to
    `z`, `{`, `|`, `}`), in each font, also on a page with no styles. The screenshots of the debugger have the same
    fault. The layout checks still work, but read the text of the screenshots on the Mac.
- `site/content` (`:site-content`, below `site` at the top of the repository, not published): the website https://rego4k.dev.
  See its README, and `site/README.md`.
  - The pages of `site/content/pages/` hold the reference: why rego4k, the builtins, signed decisions, the modules, the
    divergences from OPA, the gaps, the verification, the build and the publishing. The root `README.md` is short. It
    links to these pages. Change a page, not the README, when the reference changes.
  - A Kotlin generator writes the pages: the home page (`HomePage`, kotlinx.html, with the prose of each band in
    `home/<band>.md`), and the Markdown pages of `pages/` (commonmark-java) in the layout of `Layout`. `Contents` gives
    the order of the pages. The design system is `site/content/design-system/`. The styles of the site are `site.css`.
  - Each code block of a page that is Kotlin, Rego or a Gradle build file shows an example: the lines between
    `// example <name>` and `// example end` (`#` in Rego). The example of a Kotlin or a Rego block is in a program or
    a test of `site/examples` (`:site-examples`), with one package for each page, for example `rego4k.examples.home`,
    `rego4k.examples.why` and `rego4k.examples.docs.engine`. A test of the package runs it and checks the result that
    the page states. Below each example, a link goes to its lines on GitHub. The build files are examples of
    `BuildFilesTest` in `site/content`.
  - `SiteTest` fails for a block of Kotlin or Rego on any page, the home page included, that does not come from
    `site/examples`. Only a block of `sh`, `json` or `text` can hold its own text.
  - The docs (`/docs/`, `pages/docs/`) are the technical reference, with their own sidebar (`Contents.docs`).
  - The screenshots of the site are not in the repository. The task `:demo:screenshots` takes them with Playwright and
    Chromium on each build of the site, and the task `site` copies them into `images/`. The workflow `site` installs
    Chromium (`:demo:installChromium`) and gives `-PrequireScreenshots`. In the devcontainer, the firewall blocks the
    hosts of the browsers, so the task prints why and takes no screenshot. `SiteTest` also checks the `h1` of each page, each link in the site,
    each link to a file of the repository, the `alt` text of each image, and that a page loads nothing from another
    host except Fontshare. `ContrastTest` checks the contrast of the colour tokens. `BrowserTest` loads each page in
    the headless browser of the debugger at 390, 768 and 1440 px, in both themes. `./gradlew :site-content:shots` also saves
    the screenshots to `.scratch/site-shots/`.
  - `./gradlew :site-content:site` writes the site to `site/content/build/site`. `just site` writes it and serves it with
    `java -m jdk.httpserver`. The workflow `site` runs the tests of the site, writes the site and publishes the output
    to GitHub Pages. The repository holds no generated HTML.
  - Fonts (owner's decision, 2026-12-03): Cabinet Grotesk and Satoshi load from Fontshare, because their licence (ITF
    FFL) forbids their distribution through a public repository. JetBrains Mono is self-hosted in
    `design-system/fonts/` under the SIL OFL, with its licence.
- `modules/bundles/signing` (`rego4k-bundles-signing`): `SignedBundle.read` and `Bundle.writeSigned`, with the 13 algorithms,
  the 8 file hashes and the options of OPA. It uses only the JDK. Its layers are `files`, `config`, `jwt`, then the API.
  - The JWS, the algorithms, the PEM keys and the canonical JSON are in `rego4k-signing-utils`. They throw a `SigningException`.
    `bundleErrors` (in `jwt/`) gives it as a `BundleException` with the same message.
  - The tests verify bundles that `opa build` signed. OPA 1.23.0 verifies bundles that `writeSigned` signs.
  - `Bundle.compile(rego)` and `Bundle.data(rego)` check the manifest `roots` as OPA does (`files/Roots.kt`).
  - The test resources have a bundle that `opa build` wrote.
  - `Bundle.shake(rego, "authz/allow")` (in `shaking`) gives a `ShakenBundle`: a bundle with only the rules and the data that the
    entrypoint can reach, and the names of the builtins that it needs. `Builtins.only(names)` makes the `Builtins` of an engine from them.
    The users hash the shaken bundles, so a change to unreachable code must not change the bytes.
    - A module with no rules at or below a reachable path keeps its `package` declaration, because its package is an empty object.
    - `ShakenBuiltins.kt` lists the builtins that the resolved terms of the kept rules name, `yaml.unmarshal` for `# METADATA` blocks
      and YAML data files, and the builtins that these builtins call. A builtin declares the builtins that it calls in `Builtin.calls`.
      Today only `http.send` calls other builtins (`yaml.unmarshal` and `time.parse_duration_ns`). `rego.parse_module` does not, because it does not read annotations.
    - `ShakenBuiltinsConformanceTest` (in `rego4k-builtins-stdlib-impure`, which has the suite) shakes each OPA case, with a rule whose body
      is the query as the entrypoint. The query must give the same result with only the listed builtins.
    - `Reachability.kt` walks the rule tree from the entrypoint. It follows the resolved `data` refs of each rule.
      The walk uses a stack of iterators, not a recursion, so a long chain of rules does not overflow the stack.
    - `modules/` makes the shaken modules. `ShakenModule.kt` keeps the source text of each reachable rule (with the spans), its
      comments, and the imports that it uses. `MetadataBlocksInBodies.kt` and `MetadataChains.kt` keep the `# METADATA` blocks that the kept rules need.
    - `datafiles/` makes the shaken data files. They keep only the reachable data.
    - `WasmModules.kt`: the option `wasm` of `Bundle.shake`. `WasmModules.DROP` (the default) removes the wasm modules and the
      `wasm` entries of the manifest. `WasmModules.rebuiltBy(opa)` (in `rego4k-opa-core`) gives new wasm modules that OPA builds
      from the shaken Rego. If the bundle has no wasm modules, `Bundle.shake` does not use the option.
    - `opa build -t wasm` removes the rules of each entrypoint from the Rego of its bundle. Thus `Bundle.shake` throws a
      `BundleException` for a wasm entrypoint with no rules.
    - `dryruns/`: `Bundle.shakeDryRun(rego, entrypoints)` gives a `DryRun`: each module and data file with its original and
      shaken text, and its lines as `KEPT`, `DELETED` or `ADDED`. `Bundle.keptRules` gives each kept rule with the
      entrypoints that reach it: it reaches each entrypoint alone with `Reachability`. The shaken text is not a pure deletion (blank lines between
      the parts of a module, moved `# METADATA` blocks, JSON objects written again, YAML written again), so `lineChanges`
      compares the texts with a longest common subsequence of lines (Hirschberg, with the common start and end first).
      `LineChangesTest` checks it against a full dynamic program on 500 random pairs.
    - `Entrypoints.kt`: `Bundle.entrypoints(rego)` lists the paths of the packages and the rules, as `opa build -e` takes them.
  - `Bundle.hash(RevisionHashTreatment.INCLUDED | EXCLUDED)` (in `hashing`) gives the SHA-256 of the uncompressed tar, not of the
    `.tar.gz`, because zlib versions can compress the same tar differently. `EXCLUDED` removes only `revision` from the manifest.
    A golden test fixes the hash of one bundle, because users keep these hashes.
- `modules/opa`: the capabilities of OPA as interfaces. See `modules/opa/README.md`.
  - `opa/core` (`rego4k-opa-core`): one interface for each capability in `rego4k.opa.capabilities`: `Evaluation`
    (`query` and `data`), `Checking`, `Formatting`, `Parsing`, `BundleBuilding`, `WasmBuilding`, `PartialEvaluation` and
    `Testing`. `Toolchain` is the set that rego4k shares with OPA, with `PartialEvaluation` and `Testing`. `Opa` is the set of the `opa` binary. An error of Rego is an
    `OpaException` with `RegoException`s. `WasmModules.rebuiltBy(wasm)` takes a `WasmBuilding`.
  - `opa/command-line` (`rego4k-opa-command-line`): `Opa.cli(binary = "opa")`. Each call writes the bundle to the
    directory `bundle` of a temporary directory, and runs one `opa` command there with `-b .`. Thus OPA names the modules
    as rego4k does, and `opa build -t wasm` gives the same bytes for the same bundle. An explanation runs `opa eval` a
    second time with `--format pretty`.
  - `opa/server` (`rego4k-opa-server`): `OpaServer(http, activation)`: `Evaluation` and `PartialEvaluation` with OPA's REST
    API. A `BundleActivation` gives the bundle of each call to the server (by default the Policy API and the Data API).
    `withWasm(Opa.cli())` adds `WasmBuilding`.
  - `opa/embedded` (`rego4k-opa-embedded`): `Toolchain.embedded(rego)`, with rego4k in the process. Its partial
    evaluation is `Rego.Policy.partial` (see "Partial evaluation (design)").
- `verification/capabilities`: the contract tests of the capabilities. One suite of cases for each capability runs
  against the command line, `OpaServer` against `opa run --server`, `OpaServer` against rego4k's server, and the
  embedded `Toolchain`. A case names each engine that differs, with the reason. See its README for the differences.
- `modules/testing` (see its README): the Rego tests of policies, as `opa test` of OPA 1.23.0 runs them.
  - `modules/testing/core` (`rego4k-testing-core`): `TestRunner(rego, filter, strictBuiltinErrors, traced, parallel)`
    runs up to `parallel` tests at the same time (by default the number of processors) and gives a `TestResult` for each
    test rule in file and rule order. `PrettyReport` gives the text of `opa test` and `opa test -v`. `PolicyFiles` reads
    the files of `opa test <path>` (each `.json` and `.yaml` file is data at the path of its directory) and of
    `opa test --bundle <path>`. Its README lists the behaviour of `opa test` and the differences.
  - The runner parses the modules, and `TestRules` does the two rewrites of OPA's runner: a second rule of a test gets
    the name `test_x#01`, and a test rule with a var in its ref head gets a call of `internal.test_case`. The trace
    event `TestCase` of that builtin gives the test cases that the rule reached.
  - The query of a test is `data.<pkg>.<test>`. The compiler captures its value, as OPA's `rego` package does, and the
    runner reads it from `QueryResult.expressions`. The trace shows the capture var as `_`, as OPA's trace does.
  - The text copies a quirk of OPA's `indentingWriter`: it indents at the start of each write. Thus each line of a trace
    in `opa test -v` has two spaces after the location column and two spaces at its end (`PrettyTrace.rows`).
  - `modules/testing/junit` (`rego4k-testing-junit`): `RegoTestEngine` (package `rego4k.testing.junit.engine`, ID
    `rego4k`, registered through `META-INF/services/org.junit.platform.engine.TestEngine`) is a JUnit Platform
    `TestEngine` that discovers `RegoTestSuite` classes and objects, compiles each suite once, and runs its rules in
    parallel with real durations and single-rule selection. `RegoTestFailureHandler` is a `ServiceLoader` hook called
    when a test fails. `RegoTests.junit` gives JUnit 5 dynamic nodes, with the URI and the line of each rule.
    `DemoBundlesTest` in the demo uses it.
  - `modules/testing/debugger` (`rego4k-testing-debugger`): `RegoTestDebugger` implements `RegoTestFailureHandler` and
    registers via `ServiceLoader`, opening the time-travelling debugger (`rego4k-server-debugger`) paused on a failed
    test when `REGO4K_DEBUG` (or a user-specified env var) is set.
  - `rego4k test` of `modules/cli/opa` is the command line of `opa test` (see below).
  - Not done: the traceback of an error, the list of the values of a conflict (an evaluator change), `--coverage`,
    `--bench`, `--format json`, `--var-values`, time limits, and more than one bundle.
- `modules/cli`: the command line `rego4k`. A module for each area gives its commands; `cli/full` combines them. See
  `modules/cli/README.md`.
  - `cli/core` (`rego4k-cli-core`): `Command` (name, arguments, `Flags`, `run`), `Cli(commands)`, the dispatch with OPA's
    usage errors, and `Flags`, read as pflag reads them. A flag of OPA that rego4k does not support gives `Error: not
    supported by rego4k: --<flag>` and the exit code 1.
  - `cli/opa` (`rego4k-cli-opa`): `opaCommands(rego)`: `eval`, `check`, `fmt`, `parse`, `test` and `build`, with OPA's
    flags, output and exit codes. Its README lists the supported flags and the other flags. `check`, `fmt`, `parse` and
    `build` call the capabilities of `Toolchain.embedded`. `eval` calls `Rego`, because it prints the value of each
    expression of the query (`QueryResult.expressions`). `fmt -d` uses `org.bitbucket.cowwoc:diff-match-patch`, the Java
    port of the diff of OPA's go-diff.
  - `ComparisonWithOpaTest` of `cli/opa` runs the 244 lines of `commands.txt` with `opa` and with the commands in a new
    JVM, each in a copy of `files/`, and compares the exit codes, the outputs and the written files. A line with `!` is
    a known difference. It takes about 15 s.
  - `cli/full` (`rego4k-cli-full`): `main` with the commands of each module and OPA's builtins. `./gradlew :cli-full:cli`
    (`just cli`) writes `build/cli/rego4k.jar`, one jar with all the dependencies (the task `uberJar`, a `Jar` task with
    no plugin), and the start script `rego4k`. `just test-rego` runs `rego4k test`.
  - `cli/decision-signing` (`rego4k-cli-decision-signing`): `sign-decision`, `verify-decision`, `reproduce-decision`
    and `sign-input`. `keys/` has `SigningKeyFlags` (`--signing-key`, `--signing-algorithm`, `--signing-chain`,
    `--signing-key-id`) and `TrustFlags` (`--<prefix>-key <id>=<PEM>`, `--<prefix>-authority`, `--<prefix>-algorithm`,
    with the prefixes `trusted` and `upstream`). The server command uses them too.
  - `cli/shaking` (`rego4k-cli-shaking`): `shake -e <entrypoint>... [-o file] <bundle>`, with `--wasm` (`opa build -t
    wasm` through `Opa.cli(--opa)`) and `--dry-run` (`-f pretty` or `-f json`).
  - `cli/server` (`rego4k-cli-server`): `run --server`, with OPA's `-s`, `-a`, `-b`, `-w` and `--skip-version-check`,
    and rego4k's `--with-docs`, `--with-debugger`, `--with-shaking`, the signing key, the upstream trust,
    `--signed-input`, `--budget-time` and `--budget-steps`. It rejects the other flags of `opa run`. Its `ComparisonWithOpaTest` compares the Data API with
    `opa run --server`.
- `modules/formatter` (`rego4k-formatter`): `Formatter.format(source)`, a port of OPA's `v1/format/format.go`. See its README.
  - The output is the output of `opa fmt` of OPA 1.23.0, byte for byte. `OpaFormatTest` compares the two on the modules
    of the conformance suite and on a mutation of the layout of each module. It needs `OPA_BIN` or `.bench-tools/opa`.
  - OPA's formatter reads the locations of OPA's AST. The formatter gives the same locations to the nodes of rego4k's
    AST (`Locations.kt`). If the parser changes a location, run `OpaFormatTest`.
- `modules/server/lsp` (`rego4k-server-lsp`): A language server for Rego v1 files, with Eclipse lsp4j. See its README.
  - `RegoLanguageServer(builtins, debounce)` is an lsp4j `LanguageServer`. `main` starts it on stdio with
    `Builtins.stdlib(Re2Engine)`. `./gradlew :server-lsp:installDist` writes the start script.
  - Diagnostics: the server compiles all the files of the workspace (the workspace folders and the open documents)
    together, after the changes stop for the `debounce` time. If a file does not parse, it publishes only the parse errors.
  - Names: `resolution/` resolves each name of a module to a `Target` (a data path, a local var of a `Scope`, or a builtin),
    with OPA's rules for globals: the rules of the package, the imports, `data` and `input`. `indexes/Index` answers
    the definition and references requests. It needs the locations of the terms, which the parser gives with their text.
  - Completion (`completions/`): the ref before the cursor comes from the text now. The package, the imports and the
    local vars come from the last parse that succeeded (`Workspace.lastParsedFiles`), because a document that the editor
    changes often does not parse. A `Scope` has the range of its source, so that the index finds the local vars at a position.
  - Rename (`renames/`): local vars, rules (all the occurrences of the data path) and import names (the alias, or a new
    alias for an import without one). The server rejects a builtin, `input`, `data`, a keyword and a package.
  - `OpaModulesTest` opens the modules of each OPA case. Each case must have no diagnostics, and no request may fail. A
    module whose tests have a name that starts with `Opa` (`Opa*Test.kt`) downloads the suite (`fetchOpaTests`).
- `modules/server/debugger` (`rego4k-server-debugger`): A policy debugger in the browser. See its README.
  `./gradlew :server-debugger:run` starts it on http://localhost:8181.
  `./gradlew :server-debugger:runExample` opens the example.
  - **No state in the server (user decision, 2026-12-02):** sessions do not work with a server that scales
    horizontally. All the state is in the Datastar signals of the page (`signals/Signals.kt`): the files (the modules and
    the data files, as in a bundle), the query, the input, the focused file, the closed folders of the explorer, the
    breakpoints, the current step and the recorded values. Each action sends all the signals.
  - The page is laid out as an IDE (user request, 2026-12-02): an explorer with a tree of the packages (`Explorer`
    in `models/Explorer.kt`) and the focused file in the main pane. Each step focuses the file of the step.
  - A `BundleCatalog` (`catalogs/`) gives the bundles of an application. `rego4k-server-debugger` gives the bundles of
    the decision server (`ServerCatalog`). The example inputs (`inputs/`) come from the `with input as` of the test
    rules, and from the files `examples/<name>.input.json` (`Bundle.exampleInputs`, a convention of rego4k).
  - `replays/`: each request evaluates the query again from the start (`Replay`). A tracer counts the steps, and stops
    the evaluation with an exception (`Paused`) at the step of the command. `Recorded.record` evaluates the query to
    its end one time at the start, with no tracer. It records the time, the local zone, the runtime and the version
    of the zone data, and the result or the builtin error of each impure call, through `ImpureCalls` of core
    (`Prepared.result(impureCalls = ...)`). Each replay gives these again, so it gives the same steps.
  - `main` makes one `Rego` with a `RegoCache`. Make one `Rego` for all the requests, never one for each request.
  - `recordings/`: the state of an evaluation from its trace (`Recording`): the bindings, the last read (`LastRead`),
    the last location and the output document. `DocumentIndex.examined` finds the part of the input or the data that a
    read examines, by the identity of the values. For a value that the policy made (`object.union`, `with input as`),
    it finds the first part on the path of the read that is a part of the documents, or no part.
  - `models/`, `components/` and `pages/`: the page is HTML from kotlinx.html. `DebuggerComponents` has one function
    for each part, with a typed model of the part. `DefaultComponents` is the default look, with `debugger.css`. The
    server puts the layout in the element `debugger`, and each response replaces it. `on(action)` and `bind(field)`
    write the Datastar attributes, so a custom component cannot break the protocol.
  - `scripts/` (user decision, 2026-12-04): the repository owns no JavaScript outside a Rocket web component (Rocket
    is the web component layer of Datastar), except `first-paint.js`, the inline script in the `head` that sets the
    theme before the first paint. `Script` lists `datastar.js` (Datastar 1.0.5 with Rocket beta.3) and the
    components `<rego-editor>`, `<request-failure>`, `<scroll-into-view>` and `<theme-switch>`. The debugger and the tree shaking page load
    and serve each one. The demo and the site use `<theme-switch>`. The CSP of the demo allows the inline script by its
    SHA-256 (`Themes.FIRST_PAINT_SOURCE`). In the WebKit of JavaFX, a `MutationObserver` delivers its records after the
    script of `Browser.eval`, so a test waits for the effect of a change of an attribute before it clicks.
  - `colours/` and `components/Editors.kt`: each editor is a `textarea` with transparent text over a `pre` with the
    coloured text. The server colours Rego with `RegoTokens` of core, and JSON with `jsonTokens`, for the first page
    and the code view. At each key, the browser colours the text with the Rocket web component `<rego-editor>`
    (`scripts/rego-editor.js`), with a port of the two scanners (user decision, 2026-12-02: the round trip was too slow). `OpaColoursTest` runs it in GraalJS and compares
    its tokens with the tokens of the server. `POST /api/texts/{field}` (200 ms after the last key) patches only the
    errors, with their marks, not the signals, so that it cannot change the text while the user writes.
  - `server/`: an http4k contract with typed lenses (`Lenses.kt`) and `/openapi.json` (OpenAPI 3 with Kondor, the JSON
    library of http4k in rego4k). Each response is a stream of `datastar-patch-signals` and `datastar-patch-elements`. The server
    serves the Datastar client 1.0.5 in the bundle with Rocket beta.3 (`scripts/datastar.js`, MIT licence, SHA-256 in `DebuggerTest`).
  - The task `pageFiles` (in the `build.gradle.kts` of the module) copies `datastar.js` and `debugger.css` to an output directory of the
    main source set, with no `resources` source set. The server reads them from the classpath, so it works in any
    working directory. `WorkingDirectoryTest` runs `main` in an empty directory.
  - `PageTest`, `ReplayTest` and `ComponentsTest` use `DatastarWebDriver` (`http4k-testing-webdriver-datastar`): the
    page in memory, in the same process. It runs the Datastar attributes but no JavaScript, so it cannot press a key.
    Each key has a button with the same action.
  - `BrowserTest` loads the page from the real server in a headless browser (`Browser`, in the test fixtures, so that
    the tests of the site use it too): the WebKit engine of JavaFX
    (`WebView`) on Monocle. It tests only what the driver cannot: WebKit runs Datastar (ES modules, the streamed
    responses of `fetch`), and the keys work. Datastar is ready when it has bound the query field. The jars of JavaFX
    come from Maven Central, with the native libraries of each platform. The container has no Chromium and no Firefox.
  - The container has no Pango, so JavaFX writes errors of `libjavafx_font_pango` and `GlyphLayout` to the output of the
    tests. They do not stop the tests, with one exception: WebKit draws a native radio button as a JavaFX control, which
    needs Pango, and then no page of the test loads. Give each radio button `appearance: none`. Without Pango, WebKit draws no glyphs for the characters U+0070 to U+007F (`p` to `~`)
    in a font that has no glyph for U+007F. `BrowserTest` writes `build/screenshots/debugger.png`. For a screenshot with all
    the glyphs in the container, run the test with a `FONTCONFIG_FILE` that selects fonts with a glyph for U+007F. The
    container has no such font. A copy of DejaVu works if its `cmap` maps U+007F too: change the end of the segment
    that ends at U+007E to U+007F, in the format 4 and the format 12 subtables.
  - Round trips (2026-12-02, load 3): 1.4 ms to 18 ms for the steps 10 to 10000, with the cache. See the module README.
- `verification/benchmark`: The benchmark against native OPA and OPA wasm. See `verification/benchmark/README.md`.
  - `./gradlew benchGate` (every 10th case, about 6 minutes) and `./gradlew benchNightly` (all the cases) time native OPA
    and rego4k on HotSpot, interleaved. Then `benchThresholds` compares the ratio of rego4k to native OPA, for all the
    cases and for each group of categories, with `thresholds.txt`. It also fails for a wrong result of rego4k.
  - The margins find large changes only, about 1.6 times slower on a machine with a low load. Before `benchGate` can
    run, `./gradlew benchPrepare` must write the cases to `build/bench/`.
  - Finding (2026-12-01): rego4k on HotSpot took 0.51 to 0.87 of the time of native OPA, not 0.27 as in the last full
    run ("Performance" in `site/content/pages/verification.md`). A bisect found commit `4e0921c` ("Exclude the rules that OPA's rule index excludes"): it made
    rego4k 2.5 times slower than its parent. On 2026-12-02, `benchGate` still gave 0.667 after the port of OPA's trie.
  - Fix (2026-12-02): a profile with JFR of the benchmark found these causes. An interleaved A/B (each third case, 757
    cases, 2 passes) measured the gain of each fix as the geometric mean of the ratio of the times:
    - Each query made a new `Evaluator`, so it built the rule index of each node again, with the rewrite of the
      bodies into OPA's form. Now `RuleIndexes` builds the indexes when the policy is made: 0.48.
    - `Call.opName` joined the parts of the operator at each read: 0.85.
    - `evalPartialRules` made the name of the rule for each evaluation: 0.98.
    - Since the walk of deep terms, `evaluable` started a trampoline for each term that the evaluator unifies: 0.86.
    - `constantValue` made a `DeepRecursiveFunction` for each call: 0.97.
    - The early exit computed the constants of the heads at each evaluation, and a lookup walked the trie even when
      it reads no value: 0.93.
    Together, rego4k became approximately 3.2 times faster. Three runs of `benchGate` then gave 0.23 to 0.25 (rego4k
    3.4 µs to 3.6 µs, native OPA 13.6 µs to 15.7 µs), and the thresholds use this state.
  - The 1.3 times between `9faef6c` (2026-11-29) and the parent of `4e0921c` (`d95c2ce`): an interleaved run gave 1.17
    for the whole range. Commit `511900d` ("Use one rule for can be evaluated") gave 1.10 against its parent: the
    evaluator decides each term with the rule of the compiler, so that the two cannot disagree. This is the cost of a
    correctness fix. The fast path of `evaluable` for a scalar, a var and a simple ref removes most of it. Commit
    `4f199c8` (the recursion check in each context) gave 0.98 against its parent: no cost.
  - Measure with free memory: on 2026-12-02 the machine used its swap (15 of 15 GB used), and the runs at that time
    were not valid. Examine `free -g` before a run, and give the load and the free memory with each result.
- `verification/fuzz`: The fuzzer. It examines properties of rego4k (targets) on generated cases, for example "rego4k gives
  the result of OPA" (`opa/programs`) or "the residual queries keep the meaning of the query" (`partial/soundness`).
  `./gradlew fuzz -Ptargets=<regex> -Pseed=1 -Pcount=10000` writes `build/fuzz/report.md` and a reproduction of each
  finding. See `verification/fuzz/README.md`, with "Add a target".
  - The facility: `targets/` (`Target`, `Case`, `Examiner`, `Verdict`, `Fault`), `rounds/` (the threads, the time limit of a
    case, the shrinker, the gate), and `records/` (the findings, the reports, the history of `verification/reports`). The
    targets: `differential/` (OPA), `shaking/` (tree shaking), `partial/` (partial evaluation). `Targets.kt` registers them.
  - `./gradlew fuzzGate` examines the first indexes of seed 1 of each target, and compares the broken cases with
    `known-differences.txt`. Each line has a digest of the outcomes, so a known difference that changes also fails the gate.
  - `./gradlew fuzzNightly` examines each target for 5 min, with the date as the seed. On `main`, the nightly workflow
    commits its report to `verification/reports` only if the targets with findings changed.
    `./gradlew check` runs only the tests of the fuzzer, because the runs need the opa binary.
  - The pre-commit hook (`.githooks`, set with `git config core.hooksPath .githooks`) runs `./gradlew check fuzzGate`.
    A fixed difference needs a case in `modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases/`.
- `verification/soak`: The long run of fuzzing and mutation testing (`./gradlew soak -Phours=48`, `just soak 48`, and
  `just soak-focus 24 'partial|shaking'` for some targets). See `verification/soak/README.md`.
  - The fuzzing runs first (a quarter of the time), then PIT. Each round and each batch is a child JVM. The state and
    the report are in `verification/soak/state/` (or `state-focus/`), so the same command continues after a stop or a
    reboot. `STOP` in that directory, or Ctrl-C, stops the run.
  - A round gives each target a new seed for 60 s. A finding is new only if its key is not the key of a known difference.
  - PIT runs on each package of each module in `modules`, the smallest first. `core`, `stdlib-pure` and `bundles-core` use the
    tests of `verification/mutation` and the gate of each target. Each other module uses its own tests in its own
    directory. With `-Ptargets`, PIT mutates only the packages of the targets, with only their tests.
  - The run waits for 3 GB free before a round and 6 GB before PIT, and stops a child if less than 1 GB is free.
- `verification/reports`: The committed reports of the long runs, and a table of the runs, the newest first
  (`./gradlew recordReport -Prun=<dir> -Ptitle=...`). See `verification/reports/README.md`.
- `verification/unused-code`: The check for unused code. `./gradlew check` runs it in each module (task `unusedCode`).
  - It reads the bytecode of the whole build. A declaration of a module must have a use in main code, tests or the benchmark.
  - It does not examine overrides, `main` functions, constants and inline functions.
- `verification/mutation`: The mutation testing with PIT (`./gradlew pitest`). See "Mutation testing"
  in `site/content/pages/verification.md`.
  - PIT mutates the main classes of core and stdlib. It runs the tests of core, stdlib, provided and impure (without the ArchUnit
    tests) and `FuzzGateTest`, the fuzz gate as a JUnit test. The tests of impure read files by a relative path, so the
    `pitest` task runs in the directory of impure.
  - `check` does not run `FuzzGateTest` (`tasks.test` is disabled in this module), because it needs the opa binary.
  - `-Pmutate=rego4k.values.*` mutates one package. `targetTests` stays `rego4k.*`: else PIT runs only the tests in
    the mutated packages.
  - A test that reads a text by a path from the directory of its own module fails in PIT, unless the module is impure,
    because PIT runs in the directory of impure. `ReplaceablePartsReadmeTest` failed in this way, and PIT stopped.
    That test is gone, because the root README no longer shows the example.
  - The first run (`-Pmutate=rego4k.values.*`, 2026-12-02) killed 292 of 322 mutants. The tests of its gaps came
    after it, for example `NumTest` and `HashCodeTest`.
  - The runs of 2026-12-03 had 2 threads, and 6 GB to 9 GB of memory was available at the start. The tests of the
    minions gave a load of 4 to 18. Another build ran for about 30 minutes of the run on `caches`: then the load was
    26, and 1 GB was available. No minion stopped with `RUN_ERROR` or `MEMORY_ERROR`. The table counts `TIMED_OUT`
    as killed, as PIT does.

    | package | mutants | killed (survived, no coverage) | time | killed after the new tests |
    |---|---|---|---|---|
    | `rego4k.values` | 322 | 303, 94% (16, 3) | 2 h 27 min | 305, 95% |
    | `rego4k.caches` | 61 | 51, 84% (10, 0) | 2 h 11 min | 55, 90% |
    | `rego4k.builtins.contexts` | 16 | 8, 50% (4, 4) | 8 min | 13, 81% (a second run) |

    The new tests are `StrTest`, `ObjTest`, `CanonicalFormTest`, `PolicyKeyTest`, `ZoneDataTest`, a test in
    `QueryResultTest` and a step in `RegoCacheTest`. A manual mutation of the code showed that each kills its mutant. The second run on
    `contexts` gave the same result.
    These mutants stay, and they are equivalent:
    - Removed calls of `Intrinsics.checkNotNullExpressionValue`, `checkNotNull` and `checkNotNullParameter` (8 in
      `values`, 5 in `caches`, 3 in `contexts`). The checked value is never null: it comes from `String.format`,
      `substring`, `toByteArray`, `Instant` or `ZoneId.of`, `!!` on the cause of an `ExecutionException` from a
      `FutureTask`, or a Kotlin parameter that is not nullable.
    - A lambda that returns null, not `Unit` (2 in `Str` line 43, `RegoText.quote` line 51, `LruCache.Entry` line 39).
      The callers ignore the result of the lambda.
    - `Str.join` line 153 (the inline `all` of the standard library): the negated `is Collection` check. Then `all`
      always examines each element, also for an empty list. The result is the same.
    - `throwIndexOverflow` removed (no coverage) in `Str.join` and `RegoText`: the inline `forEachIndexed` calls it
      only after 2^31 elements.
    - `RegoText.escape` line 70: `c < 0x10000` changed to `c <= 0x10000`. U+10000 is a letter, so `isGoPrintable`
      is true for it, and it never gets an escape.
    - `Num.format` line 65: `d.signum() < 0` changed to `<= 0`. A zero has a scale of 0, so the function returns
      before this line.
  - PIT stops the JVM of a test at its time limit. Before, each stopped fuzz gate left its OPA servers running. A
    shutdown hook did not help. Now `sh` runs each server of `OpaServer`, and stops it when the standard input of `sh`
    closes (`STOP_WITH_STDIN`). The operating system closes it when the JVM stops in any way, also with `kill -9`.
    On 2026-12-01, the machine had 13 OPA servers from earlier runs with no parent process.
- `.github/`: The GitHub Actions build. See "The GitHub Actions build" in `site/content/pages/verification.md`.
  - `workflows/build.yml`: for each push and pull request, the jobs `check`, `fuzz-gate` and `benchmark` (`benchGate`).
  - `workflows/nightly.yml`: each night, `benchNightly`, `fuzzNightly` and `pitest`.
  - `workflows/opa-latest.yml`: each day, the tests, the fuzz gate and `fuzzNightly` against the latest release of
    OPA, if it is not the pinned version. `verification/opa-latest/report.py` writes the record of the tested
    versions and the page `site/content/pages/opa-latest.md`, and the job commits them to `main`. The job fails until
    each difference is fixed or documented. See `verification/opa-latest/README.md`, and "The latest release of OPA"
    and "Update the pinned version of OPA" in `site/content/pages/verification.md`.
  - `workflows/demo.yml`: on each push to `main`, the tests of the demo, the image of the demo, and its release on
    Heroku. If the variable `HEROKU_APP` is not set, the job does not run.
    The job holds the secret `HEROKU_API_KEY`. See the comments of `.github/workflows/demo.yml`.
  - `workflows/site.yml`: on a push to `main` that changes the site, the tests of the site, `./gradlew :site-content:site`, and
    the deployment of `site/content/build/site` to GitHub Pages. The owner sets the source "GitHub Actions" and the domain
    `rego4k.dev` in the settings of Pages.
  - `workflows/codeql.yml`: on each push, each pull request and each week, CodeQL examines the Kotlin code and the
    workflows. CodeQL 2.27.6 supports Kotlin up to 2.4.2x. A newer Kotlin needs a newer CodeQL.
  - `workflows/dependencies.yml`: on each push to `main`, the dependency graph of the Gradle build, for the Dependabot alerts.
  - `dependabot.yml`: a pull request each week for the actions, and one for `libs.versions.toml`. Dependabot cannot write
    the lock files and the checksums. It does not find the modules, because `settings.gradle.kts` computes them, and it
    does not know `buildscript-gradle.lockfile`. Thus a person runs `just lock` on the branch of a Gradle pull request.
  - `workflows/scorecard.yml`: on each push to `main` and each week, the OpenSSF Scorecard. `SECURITY.md` explains how to
    report a vulnerability.
  - `workflows/zizmor.yml`: on each push, each pull request and each week, zizmor examines the workflows. Each action has
    its full SHA, with the version in a comment. A checkout keeps no token (`persist-credentials: false`), and a step that
    pushes logs in with `gh auth setup-git`.
  - `actions/setup` installs JDK 21 and Gradle with its caches. `actions/bench-tools` runs `fetchBenchTools` and keeps
    `.bench-tools` in a cache, with a key from the files that give the versions.
  - Nobody can push from the devcontainer, so the workflows did not run on GitHub yet. `actionlint` 1.7.12 found no
    errors, and each command ran locally. The first runs on GitHub must confirm the thresholds on its runners.

`./gradlew check` runs the tests and the unused-code check. The compiler treats all warnings as errors.

Each module has a `PackageDependenciesTest` (ArchUnit). It is the documentation of the package dependencies:
- In core, the packages are layers. From the bottom up, they are `values`, `encodings`, `ast`, `errors`, `builtins`,
  `parser`, `compiled`, `compiler`, `evaluator` and `rego4k`. The KDoc of the test tells what each layer may use.
- The test of each other module lists the packages of core that the module may use.
- If you add a dependency between packages, change the test and tell why in its KDoc.

These files are in `modules/core/src/main/kotlin/rego4k` and `modules/builtins/stdlib-pure/src/main/kotlin/rego4k`:
- `values/`: The Rego values. `Value.kt` holds the sealed class, the OPA order and `index`. Each subclass
  (`Null`, `Bool`, `Num`, `Str`, `Arr`, `Obj`, `SetV`) has its own file. `RegoText.kt` writes values as Rego source text.
  - `Num.text` is the text of a number, as OPA writes it. A number from source or JSON keeps its literal text
    (`1.0`, `1E2`, `-0`). A computed number gets the text of Go's `big.Float` (`Num.format`). Equality stays numeric.
  - `JsonWriter` and `RegoText` write `Num.text`. An object key that is not a string becomes its compact JSON text.
  - A `Str` holds bytes, as a Go string does. The bytes are usually UTF-8, but `base64.decode`, `base64url.decode`,
    `hex.decode` and `urlquery.decode` can give any bytes. The KDoc of `Str` tells the design.
    - `equals`, `hashCode` and the order of values use the bytes. `Str.value` is the text: each byte that is not
      UTF-8 is one U+FFFD, as in a Go `range` loop. `Str.bytes()` gives a copy of the bytes.
    - A builtin that Go implements on bytes reads `args.bytes(i)` or `args.strValue(i)`, for example the hashes,
      `base64.encode`, `concat`, `split` and `startswith`. A builtin that reads runes reads the text, for example
      `indexof`, `upper` and `count`. `strings/ByteTexts.kt` and `codepoints/CodePoints.kt` (`runes`, `runeRange`)
      help the string builtins to keep the bytes.
    - `JsonWriter` writes the text, so a byte that is not UTF-8 becomes U+FFFD, as in OPA. `RegoText` writes it as
      `\xff`, as Go's `strconv.Quote` does. `sprintf` writes the bytes for `%s` and `%v`.
    - `yaml.unmarshal` and `yaml.is_valid` reject bytes that are not UTF-8, with the messages of libyaml.
    - `rego.parse_module` gives the parser `Str.escapedText()`. In this text, each byte that is not UTF-8 is a lone
      surrogate (U+DC80 to U+DCFF). The parser reports each lone surrogate as OPA's "illegal utf-8 character", in the
      same way as a null character. `Str.ofEscapedText` gives the bytes of the line in the error again.
    - The regex builtins, `glob.match`, `uri.parse` (`GoUrl` reads bytes), `io.jwt.*`, `units.parse`, `sprintf` and
      `strings.render_template` keep or read the bytes, as OPA does. `JsonReader.unmarshal`, `parse` and
      `parseFirst` take a `Str`, so that a message shows a byte that is not UTF-8 as `'\xff'`.
    - The messages of `to_number`, the time builtins, `semver.compare`, `uri.parse`, jwk and fastjson quote the
      bytes, as Go's `strconv.Quote` does.
    - `strings.render_template` reads its variables as OPA's `ast.As` does: it writes their Rego text and reads the
      text as JSON. Thus a set, a key that is not a string, or a control character is a JSON error.
    - An A/B bench on 757 cases (`--every=3`, 2 rounds) gave a change of +0.3% and -0.5% in the geometric mean.
      Two runs of the same commit differed by 5% to 6%, so the cost of the bytes is not measurable.
- `errors/`: `RegoException`, the error of a parse, a compile or an evaluation. It uses the OPA error codes.
- `types/`: The types of values, as OPA's type checker sees them (`v1/types` in OPA). `Type.kt` has the scalar types and
  the functions that make types (`Type.function`, `Type.arrayOf`, ...). Each composite type has its own file. `Types.kt` has
  the operations of OPA on types (`or`, `keys`, `values`, `select`, ...).
- `builtins/`: The API that a builtin uses. There is one file for each class: `Builtin` (with its kinds `Builtin.Pure`,
  `Builtin.Provided` and `Builtin.Impure`), `Builtins` (the builtins of an engine, by name) and `BuiltinHalt`.
  `contexts/` has `PureBuiltinContext`, `ProvidedBuiltinContext`, `BuiltinContext`, `ProvidedValues` and `ZoneData`. `BuiltinException.kt` also holds its subclass `OperandTypeException`.
  `Arguments.kt` holds the functions that read the arguments of a builtin, for example `args.str(0)`.
  - A later builtin in `Builtins` replaces an earlier builtin with the same name.
- `ast/`: one file for each node class. `ast/sources/` has `Location`, `Span` and `Comment`. `ast/traversals/` has `Nodes.kt`
  (`Rule.terms()` and `Rule.exprs()`: each term and each expression of a rule) and `Vars.kt` (the vars of terms and expressions).
  - Each term has a `location`, as in OPA: the start of its first token, and its source text. The parser sets it.
    The name and each key of a rule head and of a package path have a location too, for the language server.
    The location does not take part in `equals` and `hashCode`, so the compiler can compare terms. `copy` keeps it.
  - An error of an evaluation in a query gives the text of the term, for example `x / 0: eval_builtin_error: ...`.
    A parse error and a compile error give `row:col` in a query (`Location.position`), as in OPA.
- `parser/`: The parser4k grammar. `grammar/` has `Parser` (the interface of the parser, `MetadataBlocks` and `RegoParser`, the default parser), `RegoTokens` (the tokens of any text, for editors), `Grammar`, `Scanner.kt` (OPA's scanner) and `Lexical.kt`. `annotations/` reads the `# METADATA` blocks.
  - `parser/`, `parser/terms/` and `parser/exprkinds/` have the same structure as the AST packages. The parser for an
    AST class is in the file with the same name. `Brackets.kt`, `Braces.kt` and `Some.kt` are named for their syntax,
    because each of them reads more than one AST class that starts in the same way.
  - Each parser is an extension property on `Grammar`, declared with `by parser { }`. `Grammar` holds the state of
    one parse: the source text, the furthest failure for the error message, the wildcard counter, `logicOps` and `notBodies`.
  - `terms/Term.kt` has the table of operator precedence. As in OPA, `|` and `&` bind tighter than `==`.
  - A keyword can start a ref only at the start of an expression or a rule head (`not.foo`, `Grammar.atKeywordRefStart`).
    A scalar cannot start a ref: `null.a` is a parse error.
  - `contains` is a keyword only in a rule head and in the target of `with`. In other places it is a var, for example
    in `contains(s, "a")`. A keyword cannot be the name of a rule (`checkKeywordRuleName`). Each part of a package path can be a keyword.
  - `k, v in xs` is a term (`infixTerm`) in each place except the items of a collection and the arguments of a call, as in OPA.
  - `import future.keywords.and|or|not` or `import rego.v2` enables `and` and `or`.
  - Only `import future.keywords`, `import future.keywords.not` and `import rego.v2` enable `not { }` (`Import.enablesNotBodies`).
    In other modules, `not { input.x }` negates a set.
  - `not x` is `Expr(Not(Expr(TermExpr(x))))`. The `with` modifiers of a `not` are on the outer `Expr`.
    `not not x`, `not some ...` and `not every ...` are parse errors, as in OPA.
  - If no body comes after the `|` in `[a | b, c]` or `{a | b, c}`, the `|` is a set union, as in OPA.
  - `some x` without `in` cannot have `with` modifiers, as in OPA.
  - The whitespace parsers keep each comment in `Grammar.comments`. Thus a `#` in a string is not a comment.
  - The grammar reads some terms more than one time at the same offset, for example the head of a comprehension and
    then the first item of an array. parser4k's `OutputCache` (`Parser.with`) keeps the output of the parsers of brackets,
    braces and parentheses at each offset (`Grammar.enclosedTerms`). Thus the parse takes linear time in the depth of the
    nesting. Before, each level doubled the time or more: arrays nested 24 levels deep took 24 s, and sets 16 levels deep more
    than 30 s. `Grammar.speculative` clears the cache, because an output from the cache does not record its failures again.
    A comparison of the old and the new parser on 192320 inputs (the modules and queries of the conformance suite and of
    the YAML cases, 40000 generated nestings, and 3 mutations of each) gave the same results and errors. Only the names of
    some wildcards changed: the old parser gave a new name to a `_` that it read again.
  - Each parser of the grammar is one level of `Nesting` (`grammar/Nesting.kt`). A deep nesting in the source text is
    also a deep nesting of the parsers, and a level uses up to about 1 KB of the stack. Go's stacks grow, so OPA's parser
    has no such problem. OPA stops at a recursion depth of 100000 ("max parsing recursion depth exceeded"): about 50000
    nested arrays. The first 128 levels run on the stack of the caller. Then each 8192 levels run on a new thread with a
    stack of 32 MB. Thus rego4k has no limit on the depth, except the memory. Before, 200 nested brackets gave a
    `StackOverflowError` on a stack of 512 KB.
  - `Grammar.error` makes a parse error as OPA's parser does. Its details are the line of the source and a `^` below the error.
    A character that no token of OPA starts with is an "illegal token" (`illegalCharacter`).
  - The parser gives a result or a `RegoException` for each source, and no other exception. `ParserMutationsTest`
    mutates the queries and the modules of the conformance suite (100000 sources). A backslash at the end of the source
    in a string or a template string gave a `StringIndexOutOfBoundsException` before. Now the string has no end
    ("non-terminated string").
  - `scanString` reads a string as OPA's scanner does. An escape that is not valid, for example `"a\q"`, or a backslash
    at the end of the source, is an error of the scanner. As in OPA, the errors are at the start of the string:
    "illegal escape sequence", then "non-terminated string" if the string has no end, then "illegal token".
    A template string still gives "illegal escape sequence '\q'" at the escape.
  - OPA's parser can give more than one error at the token where the parse stops. Each construct that fails there adds
    an error, from the inside out. `RegoException.errors` holds all the errors, and `rego.parse_module` gives them all.
    - `Grammar.note` adds OPA's note of a construct that finds an unexpected token after a complete part, for example
      `expected "," or "]"` after an item of an array, or `expected \n or ; or }` after an expression of a body.
    - After an expression of a body, the note can have OPA's hint, for example
      ``(hint: `import future.keywords.or` for `x or y` expressions)`` (`missingKeywordHint` in `Body.kt`).
    - `Grammar.noted` adds the note of a construct that fails because a part of it failed, for example
      `expected rule value term (e.g., r := <VALUE> { ... })`. Then OPA's first error is for the part, without a note.
    - `Grammar.noteError` adds an error of OPA without the token, for example "expected path" after the error of the
      path of an import.
    - After an error of OPA's scanner (`scannerErrors`, for example "non-terminated string" or "illegal number format"),
      each error of the parser is "illegal token". A body ends without a note before such a token (`Grammar.partEnded`).
    - A null character, or a byte-order mark after the start, makes the token that OPA's scanner reads it in an illegal
      token (`Grammar.illegalToken`). The parsers read a copy of the source text in which no parser reads the first
      character of that token. The errors give the original text.
    - OPA records some errors, and its parse continues, for example "illegal ref (head cannot be number)" for `1[0]`.
      `Grammar.recordError` keeps such an error. The parse error starts with the recorded errors, in the order of the
      parse, even if the parse does not fail after them.
    - If the operand of a binary operator fails, OPA keeps the error, and the term is the first operand. The parse
      continues at the token of the error (`Grammar.keepError`). After it, no failure goes further.
    - A template string gives only the first error of its expression (`Grammar.firstError`), as OPA does.
    - `Grammar.speculative` forgets the failures of a form that OPA tries and does not keep, for example braces after
      `if` that do not hold a set, `, v in xs` after a term, or a block `{ ... }` without `and` or `or` after it.
      As in OPA, the next `_` then gets the name that it had before the try.
  - `ParseModuleMessagesTest` mutates each module of the conformance suite one time, and compares the message of
    `rego.parse_module` with OPA. `parse-module-differences.txt` lists the known differences (41 of 2513 modules). The
    test needs the opa binary. On 14520 sources (the modules and queries of the suite, and 12000 mutations of them),
    rego4k gives OPA's message for 14318 (98.6%). The largest groups of differences that remain:
    - One more "illegal token" or note after an error of the scanner, for example after `__local|1__` or a template
      string without an end (20 sources).
    - OPA cannot write the AST of some modules as JSON, for example a number `.0` (12 sources). rego4k gives the AST.
    - The notes of sets and calls (`expected "," or ")"`) in some places, and the hint of `in` for a comma before a
      membership. A look-ahead after each comma made the parse of nested comprehensions take exponential time.
    - OPA's term cache adds an error again, for example `obj == {` before `+: "a"`.
    - `import future.keywords.or` enables `and` too in rego4k. In OPA it enables only `or`.
    - After a recorded error, OPA stops at the next statement that is not a rule, and gives no error for it.
      rego4k continues, and can give one more error.
    A module without `package` is "empty module" or "package expected", but a parse error of its statements comes first.
    As in OPA, the path of a package is a term: a call after it fails at the token after the call, and OPA examines
    the keys in brackets after it reads the whole path. `package` before a `.` or a `[` is the head of a ref.
    As in OPA, a `-` after a package or an import is "unexpected minus token" (`endedBeforeMinus`), also on a later line.
    As in OPA, a rule without `contains` and without a body is a body statement. Thus `p := 1; q := 2` is one body
    with two expressions ("multiple expressions cannot be used for rule head").
    As in OPA's `parseModule`, a body or a second `package` can be a statement (`Misplaced` in `Module.kt`). After the
    parse, each such statement is an error, for example "var cannot be used for rule name".
    OPA makes a rule of some bodies, for example `p.q`. Such a rule fails OPA's checks of Rego v1.
    OPA gives the errors of these checks after the errors of all statements, in the order of the rules. Examples are a
    body without `if`, the name `contains`, and `p.q` without `contains`. A `RuleStatement` keeps them until the end of the parse.
    `annotations/Annotations.kt` finds the `# METADATA` blocks in the comments as OPA does. A block belongs to the first
    statement below its first row (`StatementBlocks.kt`), and its scope must fit that statement.
- `compiler/`: The compiler. `Compiler.kt` has the `Compiler` interface and `RegoCompiler`, which compiles modules into a
  `CompiledPolicy` (in `compiled/`) (a tree of `RuleNode`s with `CompiledRule`s), and queries into a `CompiledQuery`.
  - `Globals.kt` (the rules of the package and the imports), `Metadata.kt` (`rego.metadata.*`),
    `Paths.kt` (data paths of packages and heads), `QueryCaptures.kt` (the captures of OPA's `rego` package in a query),
    `DefinedRules.kt` (the rules that always give a value, as OPA's compiler sees them).
  - The compiler has stages in the order of the stages of OPA. A stage with an error stops the compile. Thus a program
    with more than one error gets the errors of OPA. `stages/` has them: `PolicyCompile.compile` and
    `QueryCompile.compile` are the lists of the stages, and each stage is a private function with its KDoc. The stages
    share the state of one compile (for example `UniqueNames`), so a stage out of order is dangerous: thus they are private.
    The change to stages (2026-12-03) kept the output: the dump of each compiled policy, query and error was byte for
    byte the same on 25392 cases (3000 generated programs of seed 7 with their transformations, the mutated conformance
    cases and the YAML cases of `rego4k-builtins-stdlib-impure`), with 1716 errors of modules and 577 errors of queries.
  - `checks/`: the static checks of OPA. Each check gives a list of errors.
    - `Errors.kt`: `CompileErrors` collects the errors of the stages. Some errors (for example "declared var x unused") do
      not stop the compile. OPA sorts the errors by location (file, row, then column), and then by their text. An error
      without a location comes last. The compile throws the first error, and `RegoException.errors` holds all of them.
      `RegoException.report` gives their text as OPA does, for example "2 errors occurred: ...".
    - OPA keeps at most 10 errors. For modules, it adds the error "error limit reached" after the 10th error and stops.
      For a query, it adds this error only if the query has more than 10 errors.
    - OPA does not sort the errors of a query. The unsafe vars of one expression have the same location, and their
      order comes from a Go map. Thus OPA's first error can change from run to run. rego4k sorts them by their text.
    - `LocalVars.kt`: the declarations of local vars ("var x referenced above", "declared var x unused", ...).
    - `RuleConflicts.kt`: rules that conflict (`checkRuleConflicts` in OPA).
    - `FunctionCalls.kt`: calls with the wrong number of arguments.
    - `WithTargets.kt`: the targets of `with` modifiers (`validateWith` in OPA). For example, a modifier cannot replace
      a part of the value of a rule, or a generative builtin such as `walk`.
    - `RuleGraph.kt`: `RulePath` holds the paths that a rule uses. `RuleGraph` gives the rules that each rule uses,
      and the rules that use it. A tree of the rule paths finds them, so the time does not grow with the square of
      the number of rules. The recursion check, the type checker and `Dependents` use the graph.
    - `Recursion.kt`: rules that use themselves ("rule data.p.p is recursive: ..."). The search for a cycle starts only
      from the rules that can be on a cycle.
    - `safevars/`: OPA's safety check ("var x is unsafe").
      - `UnsafeVars.kt`: the check of the heads and the bodies. It gives OPA's order of each body, for the type checker.
        It does not order the bodies that rego4k evaluates: the resolution orders them (`safety/`).
        If only the order of rego4k finds an unsafe var, that error comes in the last stage.
      - `vars/`: the vars that an expression reads and binds, as OPA's safety check sees them.
        - `VarWalk.kt`: the walks that collect the vars of a term, an expression or a `with` modifier.
        - `ExprVars.kt`: the vars of each expression of one check. It walks each expression only one time.
        - `OutputVars.kt`: the vars that an expression binds (`outputVarsForExpr` in OPA).
        - `Unifier.kt`: the vars that the unification of two terms binds (`Unify` in OPA).
      - `Expansion.kt`: the rewrites that OPA does before its safety check, on a rule as the parser gives it
        (for example, a nested call becomes an expression with an output var, and a declared var gets a unique name).
      - `PrintCalls.kt`: the vars of the arguments of `print` must be bound or declared before the call ("var x is undeclared").
      - `TemplateStrings.kt`: the vars of a part of a template string that is not a var must be bound by an expression
        of the body, in any order ("var x is undeclared").
      - `Bindings.kt`: the vars that each expression binds for `PrintCalls` and `TemplateStrings`. OPA examines `print` and
        template strings before it moves nested calls and `with` values. Thus `Bindings` puts the terms of `Moves.moved`
        back into their expression before `outputVars` reads it. For example, the ref `data.a[t]` in one argument of a
        call binds `t` for a nested call in another argument.
  - `typecheck/`: OPA's type checker (`check.go` and `env.go` in OPA). It examines the rules after the rewrites of
    `Expansion` and in the order of `UnsafeVars`, as OPA does. A type error has the code `rego_type_error`.
    - `TypeChecker.kt`: the `TypeChecker` interface, a part of the `Compiler`. It is volatile (`@Rego4kVolatile`).
      `TypeChecker(builtins)` gives `RegoTypeChecker`, OPA's type checker. It finds the types of the rules (`RuleTypes`),
      in the order of their dependencies. A `CompiledPolicy` keeps them for the queries. Two type checkers are equal if
      their builtins have the same signatures (`FunctionType.signature`, with the names of the args).
    - `BodyChecker.kt`: the check of a body: calls, `=`, `in` and `with`. As in OPA, it does not examine the body of `every`,
      and it does not examine the calls and the unifications of an operand of `and` or `or`. It examines the refs and
      the comprehensions of an operand. Thus `y == true or ...` does not give `y` a type.
    - `Dependents.kt`: the rules that a `with` modifier on `data` can change. They have any type in the expression.
    - `RefChecker.kt`: the keys of refs. `Unification.kt`: OPA's `unify1` and `unify2`. `unifies` is in `rego4k.types`.
    - `environments/`: the types of vars and refs (`env.go` in OPA).
      - `TypeEnv.kt`: the types of the vars and the refs of one body, and the type at the end of a ref path.
      - `TypeTree.kt`: a tree of types by the path of a ref, and `mergeTypes`.
      - `ConstantKeys.kt`: the JSON value of a constant term, which is a static key of the type of an object.
    - `errors/`: the messages of type errors, as OPA writes them. `TypeErrors.kt` has the errors of calls and of `=`.
      `RefErrors.kt` has the errors of refs, with a `^` below the key that fails. `Elision.kt` writes the types with
      less detail if a line is longer than 80 characters (`check_elide.go` in OPA).
    - A builtin declares OPA's names of its arguments and of its result, for example
      `Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING)`. A type error shows them.
  - `compiled/`: the output of the compiler. The evaluator and tree shaking use only this package.
  - `resolution/`: name resolution, with the same structure as the AST (`Rule.kt`, `Body.kt`, `Term.kt`), and `Scope.kt`.
    The compiler gives each local in a nested scope a unique name `name$N`.
    - `MovedTerms.kt`: As OPA does, the compiler moves some terms into expressions of their own: the calls of each
      function arg, each function arg that has a ref or a comprehension, each head key or value (of a rule or a
      comprehension) that needs an evaluation, and each `with` value that has a ref, a call or a comprehension. Thus the refs in these terms can
      bind vars. The var of a call in a key of an object arg or in a set arg stays in the arg. It is not bound when the
      args are unified, so the function never matches, as in OPA.
      As OPA does (`expandExpr`), each call that is nested in an expression moves into an expression of its own before it
      (`moveNestedCalls`), in the order in which `evalList` evaluates the calls in place. A call in a ref path moves too.
      If its args are not bound, the safety order puts the ref first, and the ref enumerates the keys for the var of
      the call. A template string moves as one term, because OPA makes it a call. As in OPA, a placeholder that refers to
      rules that always give a value (`DefinedRules.kt`) is the set of the ref, not a closure. Thus the evaluator
      continues at the first value of the rules, and an error of the continuation comes before a conflict of the rules.
      Each argument of `print` becomes a set comprehension, as in OPA.
    - `Not.kt`: As OPA does, the compiler evaluates the calls and the refs of a `not` of one term before the `not`.
      Thus `not input.x < 5` is undefined if `input.x` is undefined. It moves the calls before the safety order,
      and the refs after it. A module that enables `not { }` keeps these terms in the `not`, as OPA does.
  - `safety/`: `Safety.kt` orders each body so that an expression comes after the expressions that bind its vars.
    As in OPA, it makes passes over the body. A pass adds each expression that is safe, in the order of the body.
    `Outputs.kt` gives the vars that an expression binds. `Evaluable.kt` tells if a term can be evaluated.
    The rule for "can be evaluated" is in `ast/traversals/Evaluable.kt`. The evaluator uses the same rule
    (`canEval`) to order the terms of a list. Thus the two cannot disagree.
    The compiler orders each nested body (a comprehension, an `every` body, a group) too. An unsafe var in a nested
    body, or a head var that the body does not bind, is an unsafe-var error.
- `evaluator/`: A CPS evaluator over a mutable Env with undo. Its functions are suspend functions on a trampoline.
  - `Evaluator.kt` holds the `Evaluator` interface, a part of `Rego`, and `QueryResult`. `Evaluator()` gives
    `RegoEvaluator`, an object with no state: it makes an `Evaluation` (or a `TracingEvaluation`) for each query. The
    tracer is an argument of `Evaluator.query`, so a traced evaluation is a matter of the evaluator, not of `Rego`.
  - `Evaluation.kt` holds the state of one evaluation and `query`. Its KDoc tells how the continuations work. The other files hold
    the evaluation as extension functions on `Evaluation`, one file for each part. The parts of an `Evaluation` are not
    components: they share its state and the order of its steps, so a user replaces the whole `Evaluator`. `documents/` holds the parts that
    read documents, `rules/` holds the evaluation of rules, and `contexts/` holds the state of an evaluation:
    - `Bodies.kt`: bodies and expressions, `not`, `some ... in`, `every`, `and` and `or`.
    - `With.kt`: `with` modifiers.
    - `Terms.kt`: terms, comprehensions and template strings.
    - `analysis/ConstantValues.kt`: the values of terms that need no evaluation (`knownValue`, `constantValue`).
    - `analysis/EvaluationOrder.kt`: the terms that can be evaluated now (`canEval`), and the terms that need a nested
      call (`hasNestedCall`, `readsRules`).
    - `documents/Refs.kt`: refs, and the walk of a data ref along the rule tree and the base data (OPA's `evalTree`).
    - `documents/Documents.kt`: the whole data document at a path, with the base data and the `with` overrides.
    - `documents/VirtualDocuments.kt`: the whole document that the rules make at a path.
    - `rules/Rules.kt`: complete rules and the `else` chain. `rules/PartialRules.kt`: partial rules, for all keys or
      for the keys of a ref. `rules/PartialDocBuilder.kt` collects the solutions of partial rules.
    - `Calls.kt`: builtins and user functions.
    - `Unification.kt`: unification.
  - `contexts/Env.kt` holds the bindings with the undo trail. `contexts/Ctx.kt` holds the input, the `with` overrides and the caches.
    `QueryState.kt`, `FunctionOverride.kt`, `RuleEvaluation.kt` and `Cache.kt` hold the parts of `Ctx`.
  - `documents/Values.kt` and `rules/RuleNodes.kt` hold small helpers on values and rule nodes.
  - `rego4k.trampolines.Trampoline` runs the evaluation, so that the depth of the nested calls has no limit (see "Deep
    evaluations" below). The compiler uses it too (see "Nested terms"). Thus it is a package of its own, below `ast`.
  - `tracers/`: the tracer (see "The tracer" below).
  - A ref evaluates only the rules that can give its keys, as OPA does. At a node with partial rules, the evaluator
    unifies the keys of the ref with the head ref of each rule before it evaluates the body (`evalVirtualPartial`).
    A partial rule with a var in its head ref includes the rules of the nodes below it. OPA ignores the `default`
    rules and the `else` branches there.
  - A ref with a pattern takes the keys of the base data first, then the keys of the rules.
  - As in OPA, the document of a node without rules has the documents of its child nodes in the order of their keys,
    not in the order of the source. Thus the error of the rules of the first key comes first.
  - Complete rules and functions call the continuation at their first solution, and cache its value. Then they
    evaluate the other solutions to find conflicts (`evalVirtualComplete`, `evalFunc`). If all the rules have the same
    constant value, the evaluator stops after the first solution (`IndexResult.EarlyExit`, `rules/EarlyExit.kt`). The
    lookup of the rule index decides it for the candidates (`Lookup.earlyExit`).
  - `rules/indexes/` is a port of OPA's rule index (`v1/ast/index.go`): a rule or a function rule whose conditions on
    the input, the base data or the args cannot hold is not evaluated, so its errors and conflicts do not occur.
    `rules/RuleIndexes.kt` builds one `RuleIndex` for the rules of each node when `Rego.Policy` is made, as OPA's
    compiler does (`buildRuleIndices`). All the queries of the policy share the indexes. `rules/Candidates.kt` looks
    up the candidates for each evaluation. If a lookup reads no value, the index gives a result that it made when it
    was built.
    - `OpaBodies.kt` gives the body of a rule the form that OPA's compiler gives it, because the index reads that
      form: `some x in xs` becomes `x = xs[k]`, `:=` and `==` become `=`, and the refs in the operands of a call move
      into expressions of their own (`rewriteDynamics`).
    - `conditions/RefIndices.kt` reads the conditions of each body, as OPA's `refindices` does. `RuleIndex.kt` puts
      them in a trie, with one level for each ref with a value condition. `RefTable.sorted` gives the order of the
      levels, as OPA's `Sorted`. If a rule has more than one value for a ref and one of them is not a scalar, the rule
      ends at that level, and the trie does not examine its conditions on the levels below, as in OPA.
    - The index reads all the conditions of OPA 1.23.0: `=` (also `:=` and `==`), a ref alone, `in` in both
      directions, an element of a collection (`input.xs[_] == "a"`, `x := input.xs[_]; x == "a"`), a key of a
      collection of the base data (`data.g.admins[input.user]`), an iteration over a literal
      (`some x in {"a", "b"}; input.y == x`), `and`, `or`, `glob.match`, `startswith`, `endswith`,
      `strings.any_prefix_match` and `strings.any_suffix_match`. The cases are in `cases/rule-index.yaml`.
    - OPA examines the keys of the base data collections only if the rules cannot stop at their first solution
      (`mayEarlyExit` of `RuleIndex`).
    - `./gradlew fuzz -Pmode=index` compares the index with OPA's on generated programs (see `verification/fuzz/README.md`).
    - Limits: `OpaBodies.kt` rewrites the body that the compiler of rego4k ordered for safety. OPA orders the body after
      its own rewrites, so an order can differ. OPA also moves a call in a `with` value into an expression without
      `with`, and `OpaBodies.kt` does not. A key of a membership must be a scalar in a lazy `with` value. The split of
      `glob.match` and the affixes compare UTF-16 characters, not the bytes of a Go string.
  - The cache key of a function call has the args, not the output argument. The output argument is unified with the
    head value before the body, as in OPA.
  - Each `Ctx` has its own recursion check. A function mock runs with no mocks, but with the caches of its `with`, as in OPA.
  - A query gives one result for each solution, also for equal bindings. The compiler adds the captures of OPA's `rego`
    package to a query (`compiler/QueryCaptures.kt`), so a `false` value stops the query at the check of its capture.
    As in the `rego` package, a query with one expression and no iteration has no check: `1 == 2` gives one solution
    with no bindings.
  - A set term and an object term evaluate their items in OPA's order of terms, not in the order of the source.
  - If base data and rules have the same path, the base data wins. OPA rejects such a policy.
  - Packages and the parents of functions exist as `{}`.
- `stdlib/`: The standard library. `Stdlib.kt` makes `Builtins.Pure.stdlib(regex)` from the builtins of the categories.
  - Each category of builtins in the OPA policy reference has a package, for example `strings/`, `numbers/` and `tokens/`.
  - Each category package has an object with the name of the category, for example `Strings`. Its `all` property holds
    the pure builtins. The provided and the impure builtins are in `rego4k-builtins-stdlib-provided` and
    `rego4k-builtins-stdlib-impure`, in packages with the same names.
  - `go/` holds the ports of Go:
    - `GoFloat` emulates `big.Float` for arithmetic.
    - `GoFmt` implements `sprintf`.
    - `go/time/` implements the Go time layouts, `time.Parse`, `Time.Format` and `time.ParseDuration`.
    - `GoUrl` is a port of `net/url.Parse`. It checks the IP address in the brackets of a host with `go/net/ParseAddr.kt`,
      a port of `netip.ParseAddr` with Go's messages. `net.*` also uses `ParseAddr.kt`.
    - `GoTemplate` implements the part of `text/template` that `strings.render_template` uses.
    - `fastjson/FastJson.kt` is a port of the parser of `valyala/fastjson`. jwx, the JWT library of OPA, reads a JWS
      header and finds the `keys` of a JWK set with it. Its error messages are in the messages of `io.jwt.*`.
    - `globintersection/` is a port of glob-intersection v0.2.0, which `regex.globs_match` uses. Its algorithm is not
      a correct intersection: for example, `a.*` and `a` do not intersect. The port keeps this behaviour of OPA.
    - `zoneinfo/` has `TimeZones`, the zones that the time builtins know, and `FixedTimeZones`, UTC and the fixed
      offsets. The time zone data is in `rego4k-builtins-stdlib-provided`.
    - `asn1/` reads DER as Go's `encoding/asn1` (`Fields.kt`, with Go's errors) and as cryptobyte (`DerReader.kt`).
    - `x509/` is a port of `x509.ParseCertificateRequest` of Go 1.27.4, with which OPA 1.23.0 is built. It gives the JSON
      of all the fields of `x509.CertificateRequest`.
    - `x509/certificates/` is a port of `x509.ParseCertificates` of Go 1.27.4. It gives the JSON of all the fields of
      `x509.Certificate`: `Extensions.kt` has `processExtensions`, `NameConstraints.kt` and `Policies.kt` have their parts.
      The `Certificate` also has the fields that the verification reads.
    - `x509/verification/` is a port of `Certificate.Verify` of Go 1.27.4: `CertPool.kt` (`findPotentialParents`),
      `Chains.kt` (`buildChains`, `isValid`), `Signatures.kt` (`CheckSignatureFrom`), `Ecdsa.kt` (the JDK has no
      P-224), `Hostnames.kt` (`VerifyHostname`), `Policies.kt` (`policiesValid`) and `constraints/` (`constraints.go`).
    - `net/` has the IP addresses of Go's `net` package: `net.ParseIP` and `IP.String`.
  - `keys/` holds PEM, JWK, DER and signatures. The `tokens/` and `cryptography/` packages use them.
    `Jwk.kt` has the checks of jwx's `jwk.Parse` and their messages: the members, the values of `alg` and `crv`,
    and the key validation. Its result is a `JwkKey`. As in jwx, `JwkKey.export` makes the Go key (`GoKey`) only when
    a builtin signs or verifies, with the errors of jwx for a key of the wrong type for the algorithm.
    `Keys` makes the Java key from the `GoKey` when it signs or verifies. Before it signs with an RSA key,
    `RsaSigningKeys` copies Go's checks: a key of less than 1024 bits is insecure, and the values must agree (for
    example `crypto/rsa: p * q != n`). It ports `PrivateKey.precompute` and `checkPrivateKey` of
    `crypto/internal/fips140/rsa`, with the errors of `bigmod` ("input overflows the modulus").
  - `codepoints/` holds the functions for the code points of a string.
  - `regex/` holds the regex builtins. They compile a pattern with a `RegexEngine` (`RegexEngine.kt`).
    `Builtins.Pure.stdlib(regex)` in `Stdlib.kt` gives them the engine `regex`, and the JSON Schema builtins too.
    - `JavaRegexEngine` is the engine with `java.util.regex`. `Re2Engine` of `rego4k-builtins-re2` is the engine of OPA.
    - `GoRegexp.kt` holds the functions of Go's `regexp` package that do not depend on the engine: `FindAll`, `Split`,
      `ReplaceAll` and `Expand`, with Go's rules for empty matches.
    - `RegexTemplate.kt` makes the pattern of `regex.template_match`, as OPA does.
- `Rego.kt`: The public API on Values (`Rego(Builtins.Pure.stdlib(Re2Engine) + Builtin.Pure(...)).compile(...).query(...)`).
  It is the only file in the root package `rego4k`.
  - `Policy.prepare(query)` parses and compiles a query one time for repeated `eval` calls. This is like PrepareForEval in OPA.
- `encodings/`: `JsonReader` and `JsonWriter`, each in its file (JSON text, as Go's `encoding/json`).
- `verification/benchmark/`: A performance comparison of rego4k with OPA wasm (on GraalWasm) and native OPA. It uses the conformance suite and makes an HTML report.
  - See `verification/benchmark/README.md`. The thresholds are in `verification/benchmark/thresholds.txt`.
  - The tools are in `.bench-tools/`. Git ignores this directory.

## Evaluator design notes (implemented)
- **CPS over a mutable env with undo.**
  - The functions are `evalBody(body, i, ctx, env, k: Continuation)` and `evalTerm(t, ctx, env, k: ValueContinuation<Value>)`.
    They are suspend functions, and `Continuation` and `ValueContinuation` are `fun interface`s with a suspend function.
  - If a continuation returns false, the enumeration stops. `not`, `every` and existence checks use this.
- **`Ctx`** holds these items:
  - The input.
  - The data overrides (path → value).
  - The function overrides (name → value or function).
  - The caches for document values, rule values, virtual documents and function results.
- `with` makes a child Ctx. The continuation (the remaining part of the body) still runs in the *original* ctx.
- **Lazy `with` values** (`contexts/LazyOverride.kt`, `documents/LazyDocuments.kt`): in a nested body of a query, OPA
  keeps a `with` value with a ref or a comprehension as a term. rego4k copies this:
  - A ref that reaches the target walks the term, and evaluates only the part at its end. An undefined part does not
    make the other parts undefined. A read below a ref or a comprehension of the term is undefined.
  - OPA's rule index does not evaluate the term. It finds a ref of the term defined, but equal to no constant. Thus
    the lookup of the rule index is a plain function.
  - A newer `with` below the target goes into the term (`merge`), as in OPA's `mergeTermWithValues`.
  - Limit: a read above the target, or a read of a collection with a ref in the term, gets a value with the refs
    evaluated. An undefined ref, or a ref with an error, leaves out its entry, item or element. OPA keeps the term in the value. If the result
    of the query holds the term, OPA cannot write it as JSON: `illegal value: data.d`, or
    `arraycomprehension requires evaluation`. The server gives the code `internal_error`, so the fuzzer counts such a
    case as not supported. rego4k cannot keep a term in a `Value`.
  - If a builtin gets the term, OPA gives `eval_internal_error`: "built-in function internal.member_3 called with
    operand 3 that requires evaluation". OPA's source says that this error "indicates a bug in OPA". rego4k does not
    copy it, and the fuzzer counts each `eval_internal_error` of OPA as not supported (`engines/OpaFailure.kt`).
  - In a rule, OPA moves a `with` value into a var. After `with input as data.d with input.a.b as 3`, OPA's
    `mergeTermWithValues` changes the value of `data.d` in place. Then the later expressions of the body read
    `data.d.a == {"b": 3}` (g7-2610). This is a fault of OPA: a `with` modifier must apply only to its expression.
    rego4k does not copy it. In a query, OPA keeps the value as a term, and the fault does not occur.
  - An interleaved bench of the plain function of the rule index (main, branch, main, branch; each third case, 757 cases) gave a
    geometric mean of 1.06 and 0.99 for the branch. Two runs of the same commit differed by 5% and 12%, so the
    effect is inside the noise.
- **Data refs** walk the RuleNode tree and the base data together:
  1. Walk until a node has rules, or until the path ends.
  2. Compute `docValue(prefix)`. This value is the base data merged with the rule values and the values of the child nodes. The overrides are patched in. The evaluator caches this value for each ctx.
  3. Walk the remaining part of the path generatively. An unbound var enumerates the keys. A pattern unifies with the keys.
- **Rule values:**
  - Complete rules: All solutions must agree. If they do not agree, the result is a conflict. If there is no solution, the evaluator uses the `default` rule.
  - Ref-head rules and suffix rules make nested objects. If a key occurs two times with different values, the result is a conflict.
  - `contains` rules make sets.
  - If a partial set rule or a partial object rule has no solutions, its value is an empty collection.
  - The evaluator tries `else` only when the body has no solution.
  - Functions are not part of the document.
- **Functions:**
  1. Unify the arg patterns.
  2. Collect the distinct outputs. If there is more than one distinct output, the result is a conflict.
  3. If there is no output, use the default function.
  4. Cache the result for each (path, args).

  An extra arg is an output. The evaluator unifies it.
- **Long collections:** `evalList`, `unifyItems` and `unifyPairs` use a loop for each element that binds no var and
  gives one value, and a nested call only for the other elements. Thus the stack does not grow with the size of a
  collection. The search for the next term continues from the last term, so the loop is linear in the size.
  `LargeCollectionsTest` runs 100000 elements on a stack of 512 KB, and fails if the time is not linear (see below).
- **Long bodies:** `evalBody` evaluates one expression, and calls itself for the next expression in
  the continuation. The trampoline keeps the stack small (see "Deep evaluations"). An expression with `with` modifiers
  runs in the context of its modifiers, and the expressions after it run in the context of the body. `LongInputsTest`
  runs a rule body and a query of 20000 expressions on a stack of 512 KB. It fails if a step becomes quadratic.
- **Linear time in the tests:** the tests of long inputs (`onSmallStackInLinearTime` in stdlib, and the
  `LongInputsTest` of `rego4k-server-lsp`) run each case for the size n / 10 two times (the first run warms the JIT compiler),
  then for the size n. A case fails if n takes more than 30 times as long as n / 10, and more than 1 s. A linear step
  gives a ratio of about 10, a quadratic step about 100. A busy machine makes both times longer, so it does not fail
  the tests. Before, a fixed limit of 5 s failed sometimes at a load of 19 to 36 on 12 cores.
  - Measured at a load of 23 to 34: the ratios were 2.5 to 13 for the runs of more than 1 s. With a deliberate
    quadratic loop over the source text in `RegoParser`, 18 cases of stdlib failed (for example 12912 ms for 100000
    elements and 276 ms for 10000), and the `LongInputsTest` of `rego4k-server-lsp` failed (107419 ms and 1477 ms). The cases
    where the quadratic loop was a small part of the time passed: the test finds a step that dominates the time.
- **Deep terms:** The parser makes a tree of calls for a chain of operators: `1 + 1 + ... + 1` with 20000 operands is
  19999 levels deep. The compiler steps that read the terms of the source use `DeepRecursiveFunction` or a loop with a
  stack (`LocalVars`, `Expansion`, `FunctionCalls`, the resolution, `Nodes.kt` and `collectVars`). The walk over the names
  of a rule in `rego4k-server-lsp` (`RuleOccurrences`) is also deep-recursive (its `LongInputsTest`). The resolution moves
  the nested calls into expressions of their own (`moveNestedCalls`), so the safety order and the evaluator get one
  expression for each call. As OPA does, the resolution makes each placeholder of a template string a set
  comprehension, so the calls of a placeholder move into its body. `LongInputsTest` has chains of 20000 operators,
  also in a ref path and in a template string.
- **Nested terms:** `LongInputsTest` parses each kind of brackets, comprehensions, template strings and object keys
  nested 10000 levels deep on a stack of 512 KB (see `Nesting` in the parser notes). It also parses each kind nested
  30 levels deep in less than 10 s (a parse that doubles its time with each level takes minutes). Thus it fails if
  the time of the parse grows exponentially with the depth again.
  It also compiles and evaluates each of these nestings (`evaluatedNestings`), and the `LongInputsTest` of `rego4k-server-lsp`
  has 10000 levels of nested collections. OPA 1.23.0 gives the same results.
  - Each node of the AST that holds other nodes computes its hash when it is made, and `equalNodes`
    (`ast/traversals/Equality.kt`) compares two nodes with a loop. The hash of an `Expr` leaves out its location.
  - Each walk of the nesting of terms has one of three forms (see `ast/traversals/Walk.kt`): a loop with a stack
    (`walk`) for a walk that only visits the terms, a `DeepRecursiveFunction` for a recursion of one function, and
    suspend functions that the trampoline runs for a recursion of more than one function, for example through the
    bodies of comprehensions (`LocalVars`, `Expansion`, `UnsafeVars`, `PrintCalls`, `TemplateStrings`,
    `DynamicTerms`, the resolution, `Evaluability` and the type checker). One function of each cycle calls
    `checkpoint`. A `DeepRecursiveFunction` cannot call a suspend function of another receiver, for example an
    extension of `Resolver`. Thus the cycles of more than one function use the trampoline.
  - The evaluator calls some of these walks for each step, so they must cost nothing for a shallow term. `evaluable`
    decides a scalar, a var and a ref whose keys are scalars or vars without the trampoline. `constantValue` (also
    `groundValue`) runs its first `STACK_LEVELS` (100) levels on the JVM stack, and only a deeper term continues in a
    `DeepRecursiveFunction` (see `trampolines/StackLevels.kt` for the form). Before, these two walks took 20% and 3%
    of the time of an evaluation in the benchmark.
  - The checks get the bound vars of nested bodies as a chain of tests (`or` in `ast/traversals/Scopes.kt`). A loop
    examines the chain. `Scope` walks its parents with a loop. Each link of the chain first examines the test at the
    end of the chain, for example the globals. `evaluableVar` examines `input` and `data` before the bound vars. Thus a
    name that only the outermost body binds does not walk the chain.
  - Some steps walked the whole term again at each level, so their time grew with the square of the depth. Now
    `evalList` takes a nested constant collection in one walk (`groundValue`), `Evaluability` collects the vars of an
    item or of a key only for the items or keys after it, and `termOutputs` of the safety check adds the pattern vars
    of a path only one time.
  - Chains of `and` and `or`, nested `not { }` bodies and patterns with unbound vars on both sides (`[x, [1, [y, ...]]]
    = [1, [z, [1, ...]]]`) use a checkpoint of the trampoline or a `DeepRecursiveFunction` in each step: `LocalVars`,
    `FunctionCalls`, `ExprVars`, `Unifier`, `UnsafeVars`, `TemplateStrings`, `DynamicTerms`, the resolution, `unifySafe` of the
    safety order, the type checker, the rule index (`OpaBodies.kt`, `RefIndices.update`) and the evaluator (`evalCheck`,
    `unifyPairs`). `Evaluability.all` stops when the ready items bind no new vars. Before, the time of such a pattern
    doubled with each other level.
  - The checks examine each operand of `and` or `or`, each `not { }` body and each level of a pattern again with the
    levels below it, as OPA does. Before, they also walked the levels below again each time, so their time grew with
    the square of the depth: 10000 levels of `or` took about 100 s to compile, and 3000 levels of the pattern 33 s.
    Now the checks keep what they found for each level:
    - `ExprVars` (`safevars/vars/ExprVars.kt`) keeps the safety vars and all the vars of each expression for one check of
      `UnsafeVars`. `Safety` keeps all the vars of each expression for the rule (the resolution orders a nested body
      before the body around it). `PrintCalls` collects the vars before a call of `print` only if the body has one.
    - `ExprTerms` keeps the terms of each `not` and each block for the type checker (`closures` and `RefChecker`).
    - An array, a set and an object know if they have only vars, scalars, arrays, sets and objects (`Term.isPattern`).
      Such a pattern can be evaluated if each of its vars is bound, so `evaluable` walks its vars and stops at the first
      var that is not bound. `Unification` (`compiler/safety`) adds the vars of the unified pairs to one set, and a pair
      that fails removes its vars. The type checker does not compute the types of two arrays whose types are nil
      (`unify2Parts`): `unify2` unifies their items without the types.
    - `LongInputsTest` runs 10000 levels of each in linear time. Measured on 2026-12-02 at a load of 7 to 16 (compile
      and evaluation, 1000 / 3000 / 10000 levels): `or` 0.5 / 0.5 / 1.1 s, `and` 0.8 / 0.5 / 1.2 s, `not { }` 0.5 /
      0.2 / 0.5 s, the pattern 0.5 / 0.5 / 0.8 s (the first size includes the warm-up of the JIT compiler). Before:
      `or` 1.0 / 7.4 s, `and` 1.2 / 9.0 s, `not { }` 0.4 / 2.7 s, the pattern 1.5 / 33.6 s.
    - OPA 1.23.0 is quadratic here: `opa eval` takes 0.5 / 4.8 / 51 s for `or`, 0.6 / 4.7 / 51 s for `and`, 0.5 / 3.7 /
      39 s for the `not { }` bodies and 0.1 / 1.0 / 10 s for the pattern.
    - The compile of the cases of the conformance suite is not slower. An interleaved A/B on 2026-12-02 (main before
      the fixes, then the fixes; 6 JVMs of each, 3 rounds of warm-up and 5 timed rounds of the compile and the
      preparation of the query of 5190 cases, at a load of 9 to 15 and with 5.7 GB to 7.8 GB of free memory) gave a
      median of 758 ms before and 729 ms after.
    - The compile results did not change: the compiled rules, the compiled queries, the errors and the results of
      the 5190 cases of the conformance suite and of `cases/` were the same before and after each fix. A fuzz run
      (`-Pseed=20261202 -Pcount=3000`, 17058 cases) gave the same 35 differences from OPA in the same 8 groups before
      and after.
  - Limit: a nesting whose levels have many vars or terms still makes each level examine the vars or the terms of the
    levels below it, as OPA does. Then the kept sets and lists of each level have the size of the levels below it.
  - Limit: OPA's type checker examines each comprehension again for each comprehension around it (`checkClosures`),
    so its time grows exponentially with the depth of nested comprehensions. rego4k does the same, so that it gives
    the same errors: an outer environment can give other types, and OPA reports the errors of these checks too. The
    checker keeps the last result for each body while the environment does not change (`checkClosure`). This removes
    one factor of 2 for each level, but not the walk of `checkClosures`. Thus 20 levels take about 2 s. OPA needs more
    than 300 s for 300 levels.
  - Limit: the static key of the type of an object is the JSON text of the key. The text of a key that is an object
    escapes the text of its own key again, so its length doubles with each level of object keys, as in OPA.
  - Limit: `evalTerms` examines each item of a collection that is not constant (`hasNestedCall`, `canEval`,
    `refPathVars`, `readsRules`), and each examination walks the nesting below the item. Thus the evaluation of 1000
    levels of collections in comprehensions takes 1.3 s, and of 3000 levels 10 s.
  - Cost: the trampoline and the deep-recursive functions make the compile slower. The compile of the modules of the
    conformance suite took 260 ms to 290 ms before, and 350 ms to 480 ms after (the mean of 10 rounds after a warm-up,
    on a machine with other load). The compile of the queries took 160 ms to 175 ms before, and 195 ms to 265 ms after.
  - Later, `Rego` got one `Compiler`, and the compiler builds the type tree of the builtins one time. Before, each
    compile and each query put the type of each builtin into a new tree. An interleaved A/B of the compile of the
    modules and the queries of the 2270 benchmark cases (the median of 24 rounds, at a load of 7 to 20) gave: before
    the deep terms (`624fce0`) 428 ms and 134 ms, after them (`de227be`) 472 ms and 136 ms, now 423 ms and 61 ms. The
    compile of the modules now also builds the rule indexes.
  - The remaining cost of the deep terms is the frame objects of the suspend functions of the walks of more than one
    function. A version of each walk without suspend functions for shallow terms would duplicate the code, so these
    walks stay as they are.
- **Closures in long bodies:** The safety checks (`PrintCalls`, `UnsafeVars`, `compiler/safety`) and the resolution
  (`Scope.hasLocal`) get the safe vars of the bodies around a closure as a function, and do not copy them for each
  closure. `UnsafeVars` computes the outputs of the ordered expressions again only if one of them has a var that is not
  safe. `LongInputsTest` has rule bodies with 20000 comprehensions and 20000 `every` expressions.
- **Many rules:** The checks of the rules of a policy (`RuleConflicts`, `RuleGraph`, `Recursion`, the order of the type
  checker) take a time that grows linearly with the number of rules, and they use loops, not a recursion over a chain of
  rules. `LongInputsTest` compiles 20000 rules, and a chain of 20000 rules (`r0 := r1`, `r1 := r2`, ...).
- **Deep evaluations: the trampoline.** A complete rule or a function calls the continuation at its first value, and
  then looks for a conflict, as OPA does. Thus each expression, each rule read and each function call is a nested call
  of about 5 KB to 7 KB of the JVM stack. Before the trampoline, a stack of 1 MB gave about 150 levels of a chain of rules.
  Go's stacks grow, so OPA has no such limit. Now the evaluation functions are suspend functions, and
  `Trampoline.run` runs them. After 20 checkpoints, the trampoline suspends the evaluation: the calls return, their
  frame objects stay on the heap, and the evaluation continues on an empty JVM stack. `evalBody`,
  `evalList`, `unifyItems`, and the first value of a complete rule or a function do a checkpoint. Each cycle of nested
  calls goes through one of them.
  - Design: the trampoline is a hybrid. The calls run on the JVM stack, and only a bounce moves them to the heap. The
    Kotlin compiler makes the frame objects, so the code keeps its CPS form. A classic trampoline with explicit frames
    needs a rewrite of each function into steps. `DeepRecursiveFunction` puts each call on the heap. A prototype that
    bounced at each checkpoint (as `DeepRecursiveFunction` does) was about 8% slower on the bench than a bounce after
    20 checkpoints.
  - Cost: a suspend function that does more work after a call allocates a frame object at each call. The first
    prototype, with suspend lambdas as continuations, was 32% slower than the evaluator without a trampoline. With
    `fun interface` continuations and tail calls in the hot functions, the evaluator is not slower: an interleaved
    bench (main, branch, main, branch; each third case, 757 cases) gave a geometric mean of 0.94 and 0.97 for the
    branch. Two runs of the same commit differed by 1% to 2%. The loops in `walkPath` and the path of `evalList` for
    constants and bound vars save more time than the frame objects cost.
  - The evaluator has no loops for long bodies now: `evalBody` calls itself in the continuation.
    The loops kept the stack small before the trampoline. The short bench was not slower without them.
  - Rules for the code: a suspend function that only calls suspend functions as its last step (a tail call) has no frame
    object. Thus a hot function moves a call that is not a tail call into a function of its own, for example
    `evalRootRef` and `walkPattern`. `return if (c) f() else g()` is not a tail call for the compiler: write two `return`s.
    Give no default value to a parameter of a suspend function, because the call through `$default` is not a tail call.
  - `LongInputsTest` runs these cases on a stack of 512 KB: a chain of 10000 rules from its start, 10000 rule reads in a
    rule body and in a query, a chain of 10000 functions, and chains of 10000 rules through `every`, comprehensions,
    partial sets and `not`. OPA 1.23.0 gives the same results.
- **The tracer** (`evaluator/tracers/`): a `Tracer` gets each step as a `TraceEvent`. `TracingEvaluation` makes the
  events. `Tracing` holds the tracer and the current query of one evaluation.
  - Events: the events of OPA's trace (`topdown.Event`), in OPA's order: `Step` (`Enter`, `Exit`, `Eval`, `Redo`,
    `Fail`, `Duplicate` of a query, a rule or an expression), `Unify`, `Index`, `Note` and `TestCase` (of `internal.test_case`, for the test runner). Each event has the id of its
    query and of the parent query, as in OPA. A query is the query of the evaluation, a rule body, the body of `not`, a
    comprehension or the body of `every`. The events of rego4k only are `Read` (with the exact path, and the value of a
    local var as its `base`), `RuleValue`, `RuleMember` and `Error`. `Index` gives the rules and `else` branches that
    OPA's rule index skips. As in OPA, it comes at each ref to the rules, even if their value is in the cache.
  - OPA's trace shows the expressions of OPA's compiler. Thus the traced evaluation evaluates each body in OPA's form
    (`OpaRewrites`, the rewrites that the rule index uses too): `some x in xs` is `x = xs[k]`, `:=` is `=`, in a
    module `==` is `=`, and a ref in an operand of a call moves into an expression of its own. OPA evaluates these forms,
    so the results stay the same. The text of a node (`OpaText`) is OPA's text: calls in the prefix form, and the vars
    of the compiler as `__localN__`. A var of the rewrites of the trace has a number from 1000000.
  - `Explanation` (`explanations/`) gives OPA's forms `full`, `notes`, `fails` and `debug` (`lineage` in OPA), and
    `PrettyTrace` gives OPA's text with locations (`PrettyTraceWithLocation`). `OpaExplanationTest` compares the
    forms `full`, `notes` and `fails` with `opa eval --explain` for each policy in `tracers/explanations/`, and the
    form `full` for each case of OPA's suite (about 10 s, in parallel). It renames the vars of the compilers in the order
    of their first use, because the two compilers number them in other ways. On 2026-12-03, 2045 of the 2193 cases
    without an expected error gave the same text. `tracers/explanations/differences.txt` lists the others by reason,
    and `site/content/pages/divergences.md` explains them. The test fails if a listed case becomes the same.
    `TracerTest` has golden traces with the events of rego4k too (`tracers/traces/`).
  - The cost without a tracer: an A/B on 2026-12-03 (`benchJvmHotspot`, each third case, 757 cases, 2 passes, runs B,
    A, B, A at a load of 1 to 3 after the first run) compared `main` at 4b894fee (A) with the branch of OPA's events (B).
    The geometric means of B/A were 0.947, 0.946, 0.983 and 0.984. The two runs of A differed by 3.7%, and the two runs
    of B by 0.1%. Thus the hooks cost no measurable time. B is a little faster, probably because a moved call gives its
    value to its output argument, so a body has one expression less.
  - No checks without a tracer: the open members of `Evaluation` are the steps that a trace shows (`evalExpr`,
    `evalBodyNode`, `unified`, `read`, `ruleIndex`, `functionIndex`, `ruleValue`, `ruleMember`). In `Evaluation` they
    only evaluate, or do nothing. `TracingEvaluation` overrides them. `RegoEvaluator` makes a `TracingEvaluation` only for a query
    with a tracer. If the JVM did not load `TracingEvaluation`, the JIT compiler binds each call with no check of the
    class (class hierarchy analysis), and inlines the empty members. `RegoEvaluator` calls `query` on each class in its own
    branch, so that the verifier does not load `TracingEvaluation`. `Rego` calls the `Evaluator` interface one time for
    each query, not in the steps. A traced step runs in a function of its own, so
    that the hot functions keep their tail calls (see "Deep evaluations").
  - Before (until 2026-12-02), `Evaluator.tracing` (now `Evaluation`) was null without a tracer, and each hook examined it. A first A/B
    gave a cost of 3% (1.032 and 1.028; 757 cases, 2 passes, at a load of 2.2).
  - The A/B of the change on a quiet machine (2026-12-03): A is `e2e21a56` (the parent), B is `1abced8d` (the
    subclass). Each ran `benchJvmHotspot --every=3 --passes=2` (757 cases) on the same prepared cases, in the order B,
    A, B, A. The load was 0.8 to 1.6, and 6 GB of memory was free (7 GB available) during all four runs. The table
    gives the geometric mean of the ratio of the medians, and the number of cases that were faster in the second run.

    | first run | second run | geometric mean | cases faster |
    |---|---|---|---|
    | A1 | B1 | 0.997 | 431 of 757 |
    | A2 | B2 | 0.962 | 653 of 757 |
    | A1 | B2 | 0.983 | 548 of 757 |
    | A2 | B1 | 0.976 | 565 of 757 |
    | A1 | A2 (the noise) | 1.022 | 193 of 757 |
    | B1 | B2 (the noise) | 0.986 | 510 of 757 |

    All four ratios B/A are less than 1 (0.962 to 0.997). The two runs of one commit differ by 1.4% to 2.2%. Thus the
    subclass is not slower, and it is possibly 1% to 3% faster. This agrees with the cost of 3% of the checks before.
    The earlier A/Bs (2026-12-02 and 2026-12-03) ran at a load of 7 to 40, and their A/A runs differed by up to 25%.
    `-XX:+PrintInlining` shows that HotSpot inlines `Evaluator.evalExpr`, `evalBodyNode`, `unified`, `read` and
    `ruleValue` with no check of the class (`inline (hot)`, with no type guard).
  - No change of the evaluation: `OpaConformanceTest.traced` runs the whole suite with a `TraceChecker`. The depth is
    0 at the end of each query. If an exception goes out of a node, `Tracing.node` sets the depth back, because a caller
    can catch it (a lazy `with` value). The key of a read that is a ref (`data.roles[input.user]`) is evaluated again,
    with no events, only if it is a ref into `input` or `data` with known keys.
  - The parser gives each expression the source text of its location (`Expr.kt`). An expression that the compiler made
    has the location of the term that it comes from (`MovedTerms`, `moveNestedCalls`, the placeholders of template
    strings and the arguments of `print`), and a comprehension keeps its location. Then the trace and the debugger show
    the source text of the term. An expression without a term location has the location of its rule or its expression.
    If that location has no text, the trace shows the Rego text of the term (`withText`).
- **The budget** (`budgets/`, 2026-12-04): `Budget(time, steps)` limits one evaluation. `Rego(budget = ...)` gives
  it to each query, and `Prepared.result(budget = ...)` to one query. By default, a `Rego` has `Budget.UNLIMITED`.
  - `Prepared.result` makes a `BudgetMeter` for each query and puts it in the `BuiltinContext` (`meter`). The
    `Evaluation` gets it too. `Evaluation.step` spends one step and does the checkpoint of the trampoline, at each place
    that did a checkpoint before. The walk of a pattern in a ref and `some ... in` spend one step for each key, because
    their continuation can fail without a step. After each builtin call, the evaluator spends one step and the size of
    the top level of the result. The partial evaluator spends one step for each `evalExpr`.
  - The meter reads the clock after each 1024 steps. Thus the cost of a step is one addition and one comparison.
  - If the budget is used up, the meter throws `RegoException("eval_cancel_error", "caller cancelled query execution:
    ...")`, the code and the message of OPA's `topdown.CancelErr`. Each later `spend` throws again, so a `catch` of
    `RegoException` in the evaluator (a lazy `with` value, the second pass of a conflict) cannot hide it.
  - The builtins that make a large value from small arguments spend the steps first: `numbers.range`,
    `numbers.range_step`, `net.cidr_expand`, `net.cidr_contains_matches`, `replace`, `strings.replace_n`, `sprintf`
    (after each verb), `json.marshal_with_options` (a bound of the layout), `walk` and `graph.reachable_paths`.
    `test.sleep` sleeps at most until the end of the time of the budget.
  - The cost: the conformance suite (`OpaConformanceTest`, 21347 tests) took 65.5 s and 99.1 s before the change, and
    85.6 s and 68.9 s after it, in the order A, B, A, B, at a load of 20 to 45. The noise is larger than any cost. The
    machine was too loaded for `benchGate`.
- **Deep values:** `JsonReader`, `JsonWriter`, `RegoText` and `Value.compareTo` use loops with a stack, not recursion.
  `Arr`, `Obj` and `SetV` compute their hash when they are made. The YAML module uses `DeepRecursiveFunction`.
  Thus the stack does not grow with the depth of nesting. `DeepNestingTest` runs a depth of 10000 (OPA's limit) on a
  stack of 512 KB. rego4k has no limit on the depth.
- The three tests are in the package `rego4k.largeinputs` of the tests of `rego4k-builtins-stdlib-pure`.
- **Unification:** If one side can be evaluated, the evaluator evaluates it and matches the other side as a pattern. If not, the evaluator unifies arrays or objects element by element, with deferral.
  - As in OPA's `biunify`, a comprehension is evaluated only if the value on the other side can match it. A set can
    match each comprehension, but an array, an object or a scalar can match only a comprehension of its own kind. A ref
    goes before a comprehension. Thus `{1 | data.p.r} = input.o` does not evaluate `data.p.r` if `input.o` is an object.
  - The evaluator does not bind a var to a var. OPA does not need it either: it orders the body of a closure with
    only the vars that the expressions before the closure bind (`reorderBodyForSafety`). The resolution orders a
    closure body with all the vars of the bodies around it bound. If the order of the body around it takes an
    expression with its closures as local, the evaluator can evaluate a closure before the expression binds its vars.
    In `z := {x: [1][x], "b": [y | y = x; x = 0]}`, OPA evaluates the comprehension first, because a var key comes after
    a string key. Thus `compiler/safety` orders such a closure body again, with these vars not bound
    (`withLateClosuresOrdered`): `x = 0; y = x`. Before, the evaluator stopped with `cannot unify`. See the
    `safetyorder/a closure ...` cases.
- **`every`:** As OPA does, the compiler binds the domain to a new var in an expression before `every`. Thus a ref in the domain can bind vars. If the domain is undefined or is not a collection, the expression fails. See the every/*.yaml cases.
- **Builtin API (public):** `Builtin.Pure(name, type) { args -> Value? }`, `Builtin.Provided(name, type) { args -> Value? }` or `Builtin.Impure(name, type) { args -> Value? }`, with a `FunctionType` from `rego4k.types`,
  for example `Type.function(ScalarType.STRING, result = ScalarType.NUMBER)`. The compiler examines each call with the type.
  - `Builtin.Pure(name, arity)` makes a builtin with arguments and a result of any type.
  - Each builtin of the standard library has the type of OPA's `capabilities/v1.23.0.json`.
  - There is also a generative variant for `walk`: `Builtin.Pure.generative`.
  - `BuiltinException` and `OperandTypeException` are in the package `rego4k.builtins`.
- **Arithmetic must give the same results as OPA** (see `v1/topdown/arithmetic.go`):
  - Int operations are exact.
  - Division is exact only when the divisor divides the dividend. If not, the result is a big.Float quotient.
  - Go's big.Float uses a 64-bit mantissa (from SetString). It prints with `Text('g', -1)`.
  - `abs`, `round`, `ceil` and `floor` are exact only for an int in the int32 window. For another number, they use a
    big.Float with a 64-bit mantissa, so they round a large number. For example, `round(1e30)` is
    `1000000000000000000024696061952`.
  - `sum` and `product` are exact if all the numbers are integers. If not, `sum` uses a 64-bit mantissa, and `product`
    uses the 53-bit mantissa of `big.NewFloat(1)`.
  - `format_int` is exact for the text of an integer. For another text, it uses a 64-bit mantissa.
  - Comparison and equality of numbers are exact.
  - `%` works only on integers, which include integral floats. Its error texts are "modulo by zero" and "modulo on floating-point number".
  - The error text for division by zero is "divide by zero".
  - `round` rounds half away from zero.

## Partial evaluation (design)

Partial evaluation gives the conditions on the unknown parts of the documents that make a query true, as
`opa eval --partial --unknowns input.document --format json` gives them. This section is the specification of
backlog item 4. The reference is OPA 1.23.0: `v1/topdown/eval.go` (the parts that examine `e.partial()` and the save
set), `save.go`, `bindings.go`, `copypropagation/` and `query.go` (`PartialRun`), and `v1/rego/rego.go` (`Partial`).

### A second evaluator
The evaluator of rego4k computes `Value`s. A partial evaluation must keep terms that it cannot compute, for example
`input.document.owner` or a var that is bound to it. Thus partial evaluation is a second evaluator in
`rego4k.partial` (in `core`). It is a port of OPA's evaluator `topdown`, and it evaluates terms of the AST, not `Value`s:
- A binding list (`Bindings`) maps a var to a term and to the binding list of that term, as in OPA. Each query, rule
  body and comprehension body has its own binding list with its own number. When a saved term leaves its binding
  list, the evaluator adds the number to the name of each local var (`x` becomes `x3`), so that the vars of two rule
  bodies do not mix (OPA's `PlugNamespaced`).
- A ground value is a `Scalar` that holds the `Value`, also for an array, a set or an object. A collection with a var
  stays an `ArrayTerm`, a `SetTerm` or an `ObjectTerm`.
- The evaluator uses JVM recursion. It runs on a thread with a large stack, because a partial evaluation is not on
  the hot path. The normal evaluator does not change, and it has no new checks.

The evaluator evaluates the bodies in OPA's form (`OpaRewrites`, as the trace does), so that the saved expressions
are OPA's expressions. The query gets OPA's stage `RewriteEquals` of a partial query: `==` with two operands becomes
`=`. The query does not get the vars that capture the values of its expressions. The vars get OPA's names: a var
that the compiler made and a var that `:=` or `some` declares is `__localN__` in a rule and `__localqN__` in the query.
A wildcard is `$N`.

### How unknown values travel
- **The save set** holds the unknowns (refs such as `input.document`) and the vars that a saved expression binds. A
  ref is in the save set if it has a prefix in the set, or is a prefix of a ref in the set. A var is in it if it is in
  the set with the same binding list, or if it is bound to a term that is in the set.
- **The save stack** holds the saved expressions of the current query. When the query ends, the evaluator plugs the
  saved expressions with the bindings, and adds an expression `v = t` for each binding of a var of the query. The
  result is one residual query. Each solution of the query gives one residual query.
- **The support modules** hold the rules that the residual queries refer to, in the package `partial.<package>`.

### Each construct
- **A ref to an unknown**, or a unification with a term that is in the save set: the evaluator saves the
  unification (`input.document.owner = "alice"`), and adds its vars to the save set.
- **A ref that iterates** over a known collection, for example `input.x[k]` with a known `input.x`: the evaluator
  binds `k` to each key, as in a normal evaluation. If a key is unknown below a known prefix (`input` is known and
  `input.y` is unknown), the evaluator saves the ref for that key too.
- **A builtin** with an operand that is in the save set: the evaluator saves the call. Any builtin can take an unknown
  operand, because the evaluator does not call it. The nondeterministic builtins (`http.send`, `rand.intn`,
  `time.now_ns`, `uuid.rfc4122`, `opa.runtime`, `net.lookup_ip_addr` and the JWT builtins that OPA lists in
  `IgnoreDuringPartialEval`, and `json.match_schema` and `json.verify_schema`) are always saved.
- **A rule** whose body refers to an unknown: the evaluator inlines the body. Each solution of the body continues
  the query with the saved expressions of the body. A rule is not inlined, and the evaluator writes support rules,
  in these cases:
  - A complete rule with a `default`, if the query can see the default value.
  - A partial set or a partial object that the query reads as a whole document.
  - A function with a `default`.
  - A ref or a function in `--disable-inlining`, or each rule with `--shallow-inlining`. `opa eval --partial` has
    neither option by default.
  - A rule with `else` and an unknown in its ref: the evaluator saves the ref to the rule as it is.
- **`not`** with an unknown: the evaluator evaluates the negated expression partially. If the result is small (at most
  16 expressions in the product) and simple (no nested refs or calls), it inlines the complement of each residual
  query (`not input.x = 1` for `input.x = 1`). If not, it writes a support rule `__notN_N_N__` and saves `not` of it.
- **Comprehensions** with an unknown: the evaluator saves the comprehension, with the bindings of its vars as
  expressions in its body.
- **`every`** with an unknown: if the domain is known and has at most 32 items, the evaluator unrolls the body for
  each item. If not, it saves the `every` expression.
- **`with`**: if the value of a `with` on `input` or `data` is unknown, the evaluator saves the expression with its
  `with` modifiers. If not, it evaluates the expression with the value, and does not inline the refs of the expression.
- **Functions and rules with errors**: as in OPA, a builtin error makes the call undefined.

### Copy propagation
OPA's default for `opa eval --partial` is no shallow inlining. Then each residual query and each support rule gets
OPA's copy propagation: the evaluator removes the vars that only carry a value, and puts the value in their place.
`__local0__ = input.x; __local0__ > 1` becomes `input.x > 1`. The vars of the query (but not the vars that the
compiler made) and the vars of the head of a support rule stay.

### The output
`PartialResult` has the residual queries (each a body) and the support modules. `rego4k-opa-embedded` writes them as
OPA's AST JSON. The command line names the support modules `modules`, and the Compile API names them `support`.

### The cost for a normal evaluation
The partial evaluator is a separate package, and the normal evaluator does not call it. The changes on the path of a
normal query are small: `Expr` has the flag `generated`, and the compiler sets it on a few expressions. An A/B on
2026-12-03 (`benchJvmHotspot --every=3 --passes=2`, 757 cases, A is `main` at 31fa573f, B is the branch) ran in the
order B1, A1, B2, A2, A3, B3, at a load of 1 to 11. The geometric means of the ratio of the medians were:

| first run | second run | geometric mean |
|---|---|---|
| A1 | B1 | 1.047 |
| A2 | B2 | 1.219 (load 11 during B2) |
| A3 | B3 | 0.888 |
| A1 | B3 | 0.994 |
| A2 | B3 | 1.016 |
| A1 | A2 (the noise) | 0.978 |
| A1 | A3 (the noise) | 1.120 |
| B1 | B3 (the noise) | 0.949 |

The two runs of one commit differed by up to 14.5%, and the ratios B/A are on both sides of 1. Thus the cost is inside
the noise of this machine. A quieter machine can measure it with more precision.

### The comparison with OPA
`OpaPartialEvaluationTest` (in `rego4k-builtins-stdlib-impure`) runs each case through `opa eval --partial --format
json` and through rego4k, and compares the JSON. Before the comparison it gives each var a name in the order of its
first use in each body, except `input`, `data` and the vars of the query. The two evaluators number the binding lists
and the generated vars in other ways. Some support rules (and the queries of OPA) can have another order, because
OPA's order depends on these names. Thus the support rules of a module are compared in a sorted order. The cases are:
1. The policies in its directory `partial/`, with the data-filtering examples of OPA's documentation.
2. Each case of OPA's conformance suite, with `input` unknown.
3. Each case of OPA's conformance suite again, with `--shallow-inlining`. The id of such a case starts with `shallow:`.

A policy of the directory `partial/` can give the flags of `opa eval` for the inlining in the comment `# options: ...`.
A file lists the cases that are different, with the reasons. The test fails if a case that is not in the list is
different, and if a case in the list is the same.

## The API that users call

A person designs this API (see "Humans design the API" in `site/content/pages/verification.md`). On 2026-12-03, the
owner asked for less ceremony in the examples. The branch `api-sugar` is a proposal for the owner to review. Each
addition is a function, not a new type:

| Before | After | Where |
|---|---|---|
| `Rego(Builtins.Pure.stdlib(regex))` | `Rego.standard(regex)` | `rego4k.engines`, `rego4k-builtins-stdlib-pure` |
| `Rego(Builtins.Pure.stdlib(regex), cache = c)` | `Rego.standard(regex, cache = c)` | the same |
| `rego.compile(mapOf(RegoFileName("authz.rego") to RegoFile(File(dir, "authz.rego").readText())))` | `rego.compile(Path.of("policies"))` | `rego4k`, core |
| `rego.compile(mapOf(RegoFileName("a.rego") to RegoFile(source)))` | `rego.compile(RegoFileName("a.rego") to RegoFile(source))` | `rego4k`, core |
| `Jackson.toValue(Jackson.parse(body))` | `Jackson.parseValue(body)` | `rego4k.http4k` |
| `Obj.of("user" to Obj.of("roles" to Arr(listOf(Str("viewer")))))` | `Value.of("user" to Value.of("roles" to listOf("viewer")))` | `rego4k.values`, core |
| `policy.eval(q, input)?.let { Jackson.fromValue(it) }` | `policy.eval(q, input)?.toKotlin()` | `rego4k.values`, core |
| `Bundle.read(File("bundle.tar.gz").inputStream())` | `Bundle.read(Path.of("bundle.tar.gz"))` (this function was there before) | `rego4k-bundles-core` |

- `Rego.standard(regex)` gives a new engine at each call (owner's decision). It is in the package `rego4k.engines`,
  because the package rules do not let a builtin use the engine.
- `Rego.compile(vararg paths: Path)` reads each `.rego` file below a directory, in order. The name of a module is its
  path, as `opa eval -d` names it. It takes `Path`, as `Bundle.read` and `PolicyFiles.read` do. It does not take a `File`.
- `Rego.compile(vararg Pair<RegoFileName, RegoFile>)` keeps the two types. A pair of two strings is shorter, but a
  call can exchange the name and the source, and the owner decided against that.
- `Value.of` takes a `Value`, `null`, a `Boolean`, a number, a `String`, a `Map`, a `Set` or another `Iterable`.
  Other data gives an `IllegalArgumentException`. `Value.toKotlin()` gives a `BigDecimal` for a number.
- `Value.of(vararg Pair<Any?, Any?>)` gives an `Obj` from its entries, as `Value.of(mapOf(...))` does (owner's
  request on 2026-12-04). One pair also selects this overload, because a `Pair` is more specific than `Any?`.

These are not in the proposal:
- A builder for the engine, for example `Rego { builtins = stdlib + yaml }`. The named arguments of `Rego(...)`
  already show each choice, and a builder is a second way to do the same thing.
- A builder for objects, for example `obj { "user" to "alice" }`. It must hide `kotlin.to`, and `Value.of("user" to "alice")`
  reads as well.
- An infix form of a decision, for example `policy["data.authz.allow"] allows input`, or `invoke` on a prepared
  query. `policy.allowed(query, input)` and `prepare(query).allowed(input)` are already one call. `invoke` cannot show
  if it gives `allowed` or the value.
- Typed getters, for example `evalAs<List<String>>(...)`. They need an unchecked cast.
- `allowed` and `eval` with `Any?` as the input. A typing error then becomes a conversion at run time.
- An overload of `RegoTests.junit` with `Path`, and a way to read keys from files for signing. The examples still use
  `File` there.
- `Prepared.eval` gives the solutions, but `Policy.eval` gives the value. The names do not agree. A change breaks the
  API, so the owner must decide.

## Backlog

The work that is planned, in order. "Ideas to specify" in `site/content/pages/project.md` has the ideas that need a specification first.

1. **Done: the capabilities of OPA, as interfaces** (`modules/opa`, see "Layout"). The interfaces follow OPA's APIs, because OPA is the
   reference. `opa/command-line` implements each capability with the `opa` binary. `opa/server` implements the
   capabilities that OPA's REST API has, and a command-line `Opa` can fill in the build of wasm. A third
   implementation uses rego4k in the process. The tests run `opa/server` against `opa run --server` and against the
   OPA-compatible routes of rego4k's server.
   The contract tests found three differences of rego4k from OPA. Each one is a case for later work:
   - Fixed: the message of a conflict has no values and no locations. OPA 1.23.0 adds them.
   - Fixed: a query with one expression, for example `1 == 2`, has no solution in rego4k. OPA's `rego` package gives
     one solution with no bindings. This is also a difference of rego4k's Query API from OPA's.
   - Fixed: the explanation of `Toolchain.embedded`'s `data` shows the query `__result__ = data.x`. OPA shows
     `data.x = _`.
2. **Done: `opa test`**: a runner of the `test_` rules, with OPA's output (`modules/testing`), a JUnit 5 bridge, and the
   command `rego4k test`. Done later: the capability `Testing` in `rego4k-opa-core` gives the `TestResult`s of
   `rego4k-testing-core`. `Opa.cli()` runs `opa test -b . --format json`, and `Toolchain.embedded` runs `TestRunner`.
   `TestingTest` of `verification/capabilities` runs against both.
3. **Done: a command line that matches `opa`** (`modules/cli/opa` and `modules/cli/full`, see "Layout"): an uberjar with a `main` that has OPA's commands and flags for the
   capabilities that rego4k shares with OPA (`eval`, `check`, `fmt`, `parse`, `test`, `build` of a Rego bundle).
   It needs items 1 and 2. Each command parses OPA's flags and calls one capability of `Toolchain.embedded`. The output
   is OPA's output of the response, for example the JSON of `opa eval --format json`. The contract tests compare the
   capabilities, so a test of the command line compares only the flags, the output and the exit codes.
   The README of its module must say why it exists:
   - It proves that rego4k matches OPA's capabilities, with no gaps. The same command lines, with the same files,
     run through `opa` and through the jar, and a test compares the output and the exit codes. A capability that
     rego4k does not have shows as a failed command, not as a gap that nobody saw.
   - It is a replacement for `opa` where a JVM is already present: scripts, CI steps, pre-commit hooks and editor
     plugins that call `opa fmt` or `opa check` work with no change.
   - It needs no Go binary for each platform. One jar runs on each platform that has a JVM.
   - It gives users a quick way to try rego4k on their own policies, before they write any Kotlin.
4. **Done: partial evaluation** (`opa eval --partial`). `Rego.Policy.partial` gives OPA's residual queries and support
   modules, and `Toolchain.embedded` implements `PartialEvaluation`. `PartialEvaluationTest` of
   `verification/capabilities` runs against it. The design and the answers to the questions are in "Partial evaluation
   (design)":
   - The comparison: `OpaPartialEvaluationTest` runs `opa eval --partial --format json` on its own policies and on each
     case of OPA's suite with `input` unknown. 2174 of 2193 cases and all 27 policies give the same JSON. The site
     lists the differences in `site/content/pages/divergences.md`, and `site/content/pages/why.md` has the data-filtering example.
   - The builtins: each builtin can take an unknown operand. The evaluator saves the call. OPA's nondeterministic
     builtins are always saved.
   - The unknowns: the application gives refs as text, for example `input.document`, as `opa eval -u` does.
   - Done (2026-12-04): the options `--disable-inlining`, `--shallow-inlining` and `--nondeterminstic-builtins`
     (`PartialOptions`, in `Rego.Policy.partial`, the capability and `rego4k eval --partial`). `OpaPartialEvaluationTest`
     runs OPA's suite again with `--shallow-inlining`: 2158 of 2193 cases give the same JSON.
   - Done: the type check of the residual queries and of the bodies of support rules (`Compiler.passesTypeCheck`, OPA's
     `PassesTypeCheck`).
   - Done: `POST /v1/compile` in rego4k's server, with OPA's body, options, parameters and errors. `CompileApiContract`
     runs against `opa run --server` and rego4k. `PartialEvaluationTest` of `verification/capabilities` also runs
     `OpaServer` against rego4k's server.
   - Done: the transformation `partial` of the fuzz generator. After the analysis of its differences (2026-12-05),
     16 of the 4500 cases of the gate are different from OPA. `site/content/pages/divergences.md` gives the reasons.
   - Not done: the rule index in the partial evaluation. Without it, a rule with `else` branches and known conditions
     can stay as a ref in the residual query.
   - Not done: Rego text of the residual queries (`rego4k eval --partial --format pretty` and `source`), a trace of the
     partial evaluator (`--explain` and the parameter `explain` of the Compile API), and OPA's route
     `/v1/compile/{path}` with SQL and UCAST filters.
5. **Done: signed input, for authority from end to end.** An upstream system signs the input that it sends to the
   signed-decision route, and the signed decision holds the signed input. One verifier checks the whole chain. See
   "A signed input" and "The chain of authority" in `modules/signing/verifier/README.md`, and "Signed input from an
   upstream" in `modules/server/signing/README.md`. The answers to the questions:
   - The format: a DSSE envelope with an in-toto Statement, as for a decision. The subject is the SHA-256 of the
     canonical JSON of the input. The predicate type is `https://rego4k.dev/input/v1`, with `entrypoint`, `timestamp`
     and `id` (a random UUID). The input stays in the body, so a decision does not hold the input, and cosign can sign
     and verify the envelope with the input as a file. A reader accepts the in-toto `_type` of version 0.1, because
     `cosign attest-blob` of cosign v2 writes it.
   - The decision holds the whole envelope in the optional field `signedInput`. A new optional field
     does not change the predicate type. `DecisionVerifier(trust, upstreams)` verifies it and checks the digest and the entrypoint. A
     verifier with no `upstreams` ignores it.
   - The application gives `SignedInputs(upstreams, required, window, seenIds)` to `SignedDecisions.module`. With no
     `SignedInputs`, the module ignores a signed input. The body of the request holds `signedInput` next to `input`.
     Each fault gives 400 with the code `invalid_parameter`.
   - The protection against a replay is in the memory of one process, and best effort. `SeenIds` is an interface, so a
     deployment with many servers can share a store.
   - The principal and the signer of the input both stay. `SignedInput.signer` gives the key ID and the verified
     certificate chain.
   - `InputSigner` of `rego4k-signing-signer` signs an input on the JVM. The README of the verifier shows the steps for
     another language, with openssl and with `cosign attest-blob`.
   - Done later: the demo has the flags `--upstream-key` and `--upstream-algorithm` of `rego4k run --server`, or the
     environment variables `UPSTREAM_KEYS` and `UPSTREAM_ALGORITHM`. With keys, the page of the signed decisions has a field
     for the signed input, and the signed input is optional. See "Signed input from an upstream" in the
     [README of the demo](demo/README.md).

6. **Done: the demo on a directory of the user's bundles.** `demo <dir>` serves the bundles of `<dir>/bundles/`
   instead of the built-in ones. Each bundle is `rego/` (loose files, which the demo can change) or `bundle.tar.gz`
   (read-only), with `examples/<example>.json` and `README.md` next to it. See "Your own bundles" in the
   [README of the demo](demo/README.md). The answers to the questions:
   - A bundle with both forms, with no form, or with a `.rego` file next to `rego/` stops the demo at the start, with
     an error that names the directory.
   - A built bundle is read-only. The debugger shows why, and has no Save. Its examples and README can be next to it or
     inside it.
   - `rego/` is an OPA bundle directory: subdirectories, data files at any depth and the `.manifest` in `rego/`. The
     question proposed `bundles/<bundle>/.manifest`. In `rego/`, `opa build rego` and `opa test rego` read the same
     bundle as the demo, with its roots.
   - Save is an explicit action of the debugger (Save, Ctrl+S), for each file that the user changed since the page read
     it. The page keeps a hash of each file. If the file on the disk has another hash, the demo writes no file. A write
     goes to a temporary file and a rename. Then the server reloads the bundle. The debugger has this as
     `WritableCatalog`, so other applications can use it.
   - The watch compares the modification times and the sizes each second. It does not use the JDK `WatchService`,
     because on macOS the JDK examines the files only each 10 s.
   - The demo never writes outside the directory of a bundle: `InsidePaths` refuses `..`, absolute paths and symbolic
     links. With a directory, the demo listens on `localhost` unless `--host` says otherwise. The demo on Heroku keeps
     the built-in bundles, read-only.
   - The built-in bundles have the same layout. The directory `http-api` is now `default`, the name of the bundle.

7. **Done: command lines for each area, in `modules/cli/`** (see "Layout"). `cli/full` combines the commands of
   `cli/opa`, `cli/decision-signing`, `cli/shaking` and `cli/server` in the one `rego4k` jar. The answers to the
   questions:
   - The server command is `rego4k run --server`, in `cli/server`, so that `cli/opa` stays small. It copies the flags
     of `opa run --server` that the server can honour: `-s` (required, because rego4k has no REPL), `-a` (one address,
     OPA's default `localhost:8181`, or `:8181`), `-b`, `-w` (a reload each second) and `--skip-version-check` (no
     effect). The server has no TLS and no logs, so `--tls-*` and `--log-level` are errors, as each other flag of
     `opa run`. rego4k's own flags add the modules: `--with-docs`, `--with-debugger`, `--with-shaking`, the signing key,
     the upstream trust and `--signed-input=required|optional|ignored`. Without them, the server has only OPA's API,
     as `opa run --server`. A bundle with a name is `<name>=<path>`. `--budget-time` and `--budget-steps` give each
     evaluation a `Budget`, through `BudgetedRego`.
   - The commands of signed decisions have the names `sign-decision`, `verify-decision`, `reproduce-decision` and
     `sign-input`. `opa sign` signs a bundle, so each name says what it signs. `Cli` has no subcommands, so
     `rego4k decision sign` would need more code.
   - Tree shaking is `rego4k shake`, a command of its own. `rego4k build` has only OPA's flags, and OPA's `-O` is a
     different thing. With `--wasm`, the command adds the wasm modules with `WasmModules.rebuiltBy(Opa.cli(--opa))`
     after `Bundle.shake`, because `Bundle.shake` uses its `wasm` option only for a bundle that has wasm modules.
   - The shared options: the commands get the builtins in the `Rego` of `cli/full`, which has a `RegoCache`.
     `SigningKeyFlags` and `TrustFlags` of `cli/decision-signing` read the keys for the signing commands and for the
     server. `Bundle.read(path)` now reads a directory or a `.tar.gz` file. A command of decisions or of tree shaking
     reads one bundle with it, so that the names of the files, and thus the hash of the policy, are the names in the
     bundle. The server reads policy files without `-b` with `PolicySources` of `cli/opa`, as OPA's loader does.
   - Done later: `rego4k run --server` is the only command line of the server. The module `server-all` and its
     `main` are gone. `just server` builds the jar and runs `rego4k run --server`.

8. **A 48-hour run of fuzzing and mutation testing, on this machine.** The last item: run it only when the other
   items are on `main` and the code has settled. The fuzz gate runs a fixed set of seeds in minutes; this run uses new
   seeds, every transformation and every engine (rego4k, `opa eval`, `opa run --server`) for as long as it has, and
   runs PIT on every package of the library, not only `values`, `caches` and `builtins.contexts`. The fixtures that
   start it, limit its CPU and memory, save its progress so that it can resume after a stop, and write a report of
   new differences and surviving mutants are built first (in `verification/`), and tested with a short run.
   - Done (2026-12-03): the fixtures are in `verification/soak` (see its README). `just soak 48` starts the run. It
     fuzzes for 12 h, then runs PIT for 36 h, and continues from `verification/soak/state/` after a stop. Short runs
     on this machine worked: rounds against `opa eval` and `opa run --server`, PIT on `http4k-json` and on a package of
     core with the fuzz gate, the stop file, Ctrl-C, the wait for memory and the continuation of a run.
   - Not done: the 48-hour run itself. Start it when the other items are on `main`, with no other work on the machine.
   - The short runs found new keys of differences in each round, for example `DUPLICATES` for `some z in {data.p.r0[y], null}`.
     Examine them in the report of the full run.
   - PIT cannot finish all the packages in 36 h (see "Resources" in the README of the module). A second run with the
     same state continues with the batches that are left.

9. **Tests from the issues of OPA.** Read the issues of OPA (https://github.com/open-policy-agent/opa/issues), open and
   closed, that report a bug in the evaluation, the parser, the compiler, the type checker or a builtin. For each one
   that rego4k can have, add a case with OPA's result to `modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases/`,
   and fix rego4k if the case fails. Give each case the number of the issue in its note. This item reads thousands of
   issues, so it costs many tokens: do it last, and in batches (for example by label, or 200 issues at a time), with a
   record of the last issue that a batch read.
   The triage of all 1019 bug reports and 5 advisories of OPA is done (`verification/opa-issues/triaged.tsv`). These
   differences from OPA 1.23.0 remain. Each one has a reproduction:
   - In a comprehension of a query, `with count as array.reverse` is an unsafe-var error (`var array is unsafe`). OPA
     accepts it: `x := [y | y := count([1,2]) with count as array.reverse]`.
   - With `rego.v2`, rego4k accepts `not {1, 2}`, `false or {"a": 1}.a` and `{"a"}["a"] and true`. OPA 1.23.0 gives
     a parse error for a `{` operand that is not a body.
   - A recursion through a ref with a var has OPA's text "is recursive", not "may be recursive: ... (data[x].r refers
     to data.p.r if x is "p")".
   - A call of a complete rule as a function, for example `count := 5; r := count([1])`, gives "undefined function",
     not "function data.p.count has arity 0, got 1 argument". `foo() := input.foo; bar := foo()` is an error in
     rego4k, and OPA gives the value.
   - `f([][0]) if true` compiles. OPA gives "undefined ref: [][0]".
   - The compiler does not read schemas (see "Status"), so the type errors of schemas are missing.
   - The server does not decode a request with `Content-Encoding: gzip` (#6804).
   - A rule with the name `eq` gives "undefined function data.p.eq" for `set := {input.x, 1}` in the same package.
   - `json.marshal(to_number("+1"))` gives `"1"`. OPA 1.23.0 cannot write the number, so it gives an error.

10. **Done: lazy input and data, with a record of the reads, and the record of impure calls.** The specification is
    "Lazy input and data, with a record of the reads" in `site/content/pages/project.md`. The parts:
    - Core: `Value.deferred` and `CollectionHash`, the package `rego4k.sources` (`Source`, `LazyDocument`, the record of
      the reads, `ErrorHandling`, `MountedSource`, the builders and `DirtyCheck`), `Prepared.recorded`, and the package
      `rego4k.builtins.calls` (`CallRecorder`, `CallReplay`, `CallFilter` and `HiddenKeys`).
    - `OpaConformanceTest.lazy` runs each case with lazy documents, and again with only the parts that the record
      shows. All the cases pass.
    - `rego4k-http4k-json`: `Json.source` and `AutoMarshallingJson.sourceOf`.
    - The impure builtins of the standard library have filters. `HttpSendFilter` serves both `http.send`.
    - Signed decisions are `decision/v3`, with `reads` for a lazy input and `calls` for the record of impure calls.
      `dangerouslyAllowCallsInAttestations` and `--dangerously-allow-calls-in-attestations` turn on the record. The
      signer gives the query only the keys `version` and `commit` of `opa.runtime`.
    - The debugger underlines the keys of the parts of the input and the data that the whole query reads.
    Not done:
    - The benchmark of the change of the hash of `Obj`, `Arr` and `SetV` (`ab-bench.sh`, the commit of `Value.deferred`
      against its parent).
    - `DecisionSigner` reads only the input lazily. It has no mounts in `data`.
    - The command line and the server have no options for the headers that a record of `http.send` can hold. An
      application gives them with `HttpSendFilter`.
    - The debugger does not show an absent read as a ghost line.
    - A set in the result of an impure call becomes an array in a signed decision, so its replay gives an array.

11. **`rego4k eval --partial` writes the residual queries as Rego source.** Today `--format pretty` and `--format source`
    are errors, because rego4k cannot write a residual query as Rego text (see "Partial evaluation" in
    `site/content/pages/divergences.md`, and the two `!eval -d authz -p -f ...` lines in `modules/cli/opa/.../commands.txt`).
    Add a writer from the residual AST to Rego text that matches `opa eval --partial --format pretty` and `--format source`.
    Compare it with OPA in `OpaPartialEvaluationTest` and in `ComparisonWithOpaTest`. Then remove those two known-difference
    command lines and the note on the divergences page.
12. **More targets of the fuzzer.** The fuzzer of `verification/fuzz` is a facility: each target is a class and a line in
    `Targets.kt`, and gets the gate, the nightly run, the soak run, the findings and the reports (see "Add a target" in
    its README). Partial evaluation and tree shaking are its first targets after the comparison with OPA. Add these
    targets, each in its own task, in this order:
    1. Done (`signing/tampering`): the target signs a decision, then mutates the DSSE envelope (the payload, the
       signature, a digest, a field or the certificate chain). The verifier must reject each tamper or give the same
       decision, never a different one. It found a crash on a tampered certificate (now fixed, see item above).
    2. Done (`bundles/reading`): the target makes hostile `.tar.gz` archives (a header that claims a huge size, paths
       with `..`, an absolute start or odd characters, duplicate paths, many entries, deep nesting, a truncated
       archive, a pax or GNU long name, and a signed or a delta bundle). `BundleArchive.read` and `Bundle.read` must
       read each one without a crash and with bounded memory, and reject it with a `BundleException` or an
       `IOException`. A clean bundle has the same acceptance as `opa build`.
    3. Done (`budget/limits`): the target makes a pathological query whose smallest amount of work is more than the
       steps of the budget: a square iteration over the input, or a builtin that makes a large value from small
       arguments (`numbers.range`, `numbers.range_step`, `net.cidr_expand`). The query must stop with
       `eval_cancel_error`. The sizes are bounded, so a query that does not stop uses bounded memory. The step budget
       does not depend on the speed of the machine, so the target is deterministic.
    4. Done (`threads/results`): the target compiles one policy of a generated program and prepares its query one
       time. Then many threads evaluate the same prepared query at the same time, with the same input and data, and each
       thread compares its outcome with the single-threaded outcome. At the same time, the threads compile and evaluate
       small policies that share a small `RegoCache`, so the cache evicts and recompiles them under contention, and each
       thread checks that a cached policy gives the value of its own key. The property breaks if a thread gets a
       different outcome, if the cache returns the policy of another key, or if a thread throws.
    5. Done (`rest/opa`): the target sends a random or broken request to rego4k (in the process) and to
       `opa run --server -b default`, both with the same bundle. The request has a shape of OPA's REST API (the Data,
       Query, Compile or Policy API, a bundle, the health check) or a wrong method, an odd path, or random parts, with a
       valid or a broken input, query or body. The property: rego4k must never give a server error (status 500 or an
       exception) for a request that OPA answers below 500, and must copy OPA's error body shape (a `code`) on a 400.
       A request that OPA answers with a server error is not comparable.
    6. Done (`formatter/opa-fmt`): the target formats each module of a generated program with the formatter of rego4k
       and with `opa fmt`, in the plain layout and with line breaks. The text of rego4k must be the text of `opa fmt`,
       byte for byte, and a second format must agree with `opa fmt`. Where the texts differ, it says if they parse to
       the same rules (`LAYOUT`) or to other rules (`MEANING`). It skips a module that the parser of rego4k normalizes
       but `opa fmt` keeps, for example a duplicate object key. It found a crash of the formatter on a value in
       parentheses at the end of the source (now fixed). It does not run in the gate: `opa fmt` writes a keyword in a
       rule head key as a ref in brackets (`r[data.d["in"]]`) and rego4k keeps the dot, a gap that the nightly run surfaces.
    7. Done (`x509/damaged`): the target mutates valid certificates (it flips bytes, truncates, inserts bytes, zeroes a
       region, or makes random bytes) and feeds them to the port of Go's crypto/x509 through the `crypto.x509.*` and
       `crypto.parse_private_keys` builtins. The parser must not crash: an exception in it becomes an
       `eval_internal_error`, which the target re-throws so the fuzzer records a fault. For the certificate parsers,
       rego4k and `opa eval` must accept the same inputs; it does not compare the fields of a parsed certificate, nor
       the key builtins, which skip an invalid block where OPA errors. The seeds are a sample of the certificates of
       x509-limbo. Wycheproof has no X.509 certificate vectors.
