# packages

The modules of the rego4k library. Each directory with a `build.gradle.kts` is one module, and it is published as
`rego4k-<path>`, with `-` between the parts of its path. The demo of the server is an application, not a library,
so it is in [`demo`](../demo/README.md) at the top of the repository. The modules that check the library (the fuzz gate, the
benchmark, mutation testing) are in `verification/`, not here. The directories [`builtins`](builtins/README.md),
[`bundles`](bundles/README.md), [`cli`](cli/README.md), [`opa`](opa/README.md), [`signing`](signing/README.md), [`server`](server/README.md) and [`testing`](testing/README.md) are groups of
modules. Their READMEs tell why the modules of the group are separate. The module [`bom`](bom/README.md) is a Maven
BOM. It has no code, and it names the version of each module.

A module depends only on the modules that it needs, so that an application gets only the code and the dependencies
that it uses.

## The tree of packages

This tree shows each module and the Kotlin packages of its main source set. Each line tells what a package holds. Read
it in this order:
1. Read the link above a tree. It names the module and goes to the README of the module.
2. Read the tree. A name below a parent continues the name of the parent: `ast` below `rego4k` is `rego4k.ast`.

In each tree, a package usually comes before the packages that it uses. Thus the dependencies go from the top of a
module down. The `PackageDependenciesTest` of each module checks the rules of its dependencies. The README of `core`
shows the layers of `core` as a graph. The task `packageTree` fails if a tree does not name exactly the packages of its
module.

[`core`](core/README.md): the Rego engine. It parses, compiles and evaluates Rego, with no builtins of its own.
```text
rego4k                      `Rego`, the entry point, with `RegoFile`, `RegoFileName`, `BudgetedRego` and `Rego.compile` of paths and texts
├── caches                  `RegoCache`: compiled policies by the hash of their modules, the parser and the compiler
│   └── lru                 `LruCache`: the cache that evicts the policy with the earliest last use
├── partial                 `PartialEvaluator`, `PartialOptions` and `PartialResult`: OPA's partial evaluation
│   ├── evaluation          The second evaluator, on terms: expressions, unification, refs, rules, calls and closures
│   ├── forms               The rules and the query in OPA's form, with OPA's names of the vars
│   ├── saves               The unknowns, the saved expressions, the support rules and the control of inlining
│   ├── bindings            `Bindings`: the vars of a query and their terms, and the namespaces of the saved vars
│   ├── copypropagation     OPA's copy propagation of the residual queries
│   └── terms               The terms of the partial evaluator: ground values, the order of terms and the walks
├── evaluator               `Evaluator`, `Evaluation` and `QueryResult`: bodies, terms, calls, unification and `with` modifiers
│   ├── rules               The values of complete rules, partial rules and functions, and the early exit
│   │   ├── indexes         OPA's rule index: a trie that selects the candidate rules for the input
│   │   │   └── conditions  The conditions of the rule index: equalities, memberships, globs, `and` and `or`
│   │   └── conflicts       `Conflicts`: the values of the rules that conflict, for the message of a conflict
│   ├── documents           The base and virtual documents of `data`, the walk of refs and the lazy `with` values
│   ├── analysis            The analysis of terms without an evaluation: their constant values and their order of evaluation
│   ├── contexts            The context of an evaluation: bindings, caches, `with` overrides and the query state
│   └── tracers             `Tracer` and `TraceEvent`: each step of an evaluation, as OPA's trace shows it
│       └── explanations    `Explanation`: OPA's forms of a trace (`--explain`), in OPA's text with locations
├── compiler                `Compiler`, the globals of each package, the metadata of rules and the query rewrite
│   ├── stages              `PolicyCompile` and `QueryCompile`: the stages of a compile, in the order of OPA's stages
│   ├── resolution          The resolution of names: a global becomes its ref, and a local gets a unique name
│   ├── checks              OPA's compile checks: calls, local vars, rule conflicts and `with` targets
│   │   ├── graphs          `RuleGraph`: the rules that each rule uses, and the check of recursion
│   │   └── safevars        OPA's safety check of vars, with the rewrites before it and the checks of `print`
│   │       └── vars        The vars that an expression reads and binds, as OPA's safety check sees them
│   ├── safety              The order of a body for safety: an expression after the expressions that bind its vars
│   ├── typecheck           The `TypeChecker`: the types of rules, refs, calls and unifications
│   │   ├── environments    `TypeEnv` and `TypeTree`: the types of the vars and the refs of a body
│   │   └── errors          The type errors, with OPA's messages and OPA's elided types
│   └── compiled            The output of the compiler: `CompiledPolicy` with its rule tree, and `CompiledQuery`
├── parser                  The parsers of a module: package, imports, rules, heads, bodies and `with` modifiers
│   ├── exprkinds           The parsers of the kinds of expressions: `some`, `every`, `and`, `or` and `not`
│   ├── terms               The parsers of terms: scalars, refs, calls, collections, comprehensions and operators
│   ├── annotations         The `# METADATA` blocks: their YAML, their fields, their scope and their statement
│   └── grammar             `Parser`, `RegoTokens`, the state of one parse, OPA's scanner and the lexical rules
├── builtins                `Builtin` and `Builtins`: the API of builtins, with their errors
│   ├── calls               `CallRecorder` and `CallReplay`: a record of the calls of impure builtins, with a `CallFilter` each
│   └── contexts            The context of each kind of builtin, the provided values and their record, and `ZoneData`
├── budgets                 `Budget` and `BudgetMeter`: the limits of the time and the steps of one evaluation
├── sources                 `Source`: gives a document one node at a time, when the policy reads it
│   ├── builders            `FieldsSource` and `ObjectSource`: sources that fetch each key only when the policy reads it
│   ├── lazies              `LazyDocument`, and the lazy objects and arrays of a source
│   └── reads               `Read`, `ReadRecord` and `DirtyCheck`: the parts of a document that an evaluation read
├── errors                  `RegoException`: an error with an OPA error code
├── types                   The types of values, as OPA's type checker sees them
├── ast                     The nodes of a parsed module: `Module`, `Import`, `Rule`, `Head`, `Expr` and `With`
│   ├── annotations         `Annotation`: the content of a `# METADATA` block
│   ├── exprkinds           The kinds of expressions: a term, `not`, `some`, `every`, `and`, `or` and a block
│   ├── terms               The terms: scalars, vars, refs, calls, collections, comprehensions and templates
│   ├── sources             The places in the source text: `Location`, `Span` and `Comment`
│   ├── traversals          The walks of the AST: nodes, vars, scopes, equality and the order of terms
│   └── encodings           `AstJson`: a module or a node as OPA's AST JSON
├── encodings               `JsonReader` and `JsonWriter`, with the results of Go's `encoding/json`, and `AstJsonText` of `opa parse`
├── values                  The Rego values: `Null`, `Bool`, `Num`, `Str`, `Arr`, `Obj` and `SetV`, and `Value.of` of Kotlin data
├── optins                  `@Rego4kVolatile`: a declaration that can change in any release needs an opt-in
└── trampolines             `Trampoline`: it moves a deep recursion from the stack of the JVM to the heap
```

[`builtins/stdlib`](builtins/stdlib/README.md): all the builtins of OPA's library that rego4k has.
```text
rego4k.full                 `Builtins.stdlib(regex)`: the pure, provided, impure and `yaml.*` builtins
```

[`builtins/stdlib-pure`](builtins/stdlib-pure/README.md): the pure builtins of OPA's library.
```text
rego4k.engines              `Rego.standard(regex)`: a new engine with `Builtins.Pure.stdlib(regex)`
rego4k.stdlib               `Builtins.Pure.stdlib(regex)`: the pure builtins with a regex engine, and `clockBuiltins`
├── comparisons             `==`, `!=`, `<`, `<=`, `>` and `>=`, in the order of Rego values
├── numbers                 Arithmetic, rounding, ranges and OPA's limit on a number from a string
├── aggregates              `count`, `sum`, `product`, `max`, `min`, `sort` and the `in` operator
├── arrays                  `array.concat`, `array.slice`, `array.reverse` and `array.flatten`
├── sets                    `&`, `|`, `intersection` and `union`
├── objects                 `object.*`, `json.filter`, `json.remove`, `json.patch` and JSON Schema
├── strings                 `concat`, `split`, `sprintf` and `strings.*`, on bytes or on runes as in Go
├── regex                   `regex.*`, the `RegexEngine` interface and `JavaRegexEngine`, with `java.util.regex`
├── globs                   `glob.match` and `glob.quote_meta`, with the glob patterns of gobwas/glob
├── patterns                `PatternCache`: the compiled regexes and globs of the last calls
├── bits                    `bits.and`, `bits.or`, `bits.xor`, `bits.negate`, `bits.lsh` and `bits.rsh`
├── conversions             `to_number`
├── units                   `units.parse` and `units.parse_bytes`
├── types                   `type_name`, `is_number`, `is_string` and the other `is_` builtins
├── encodings               The base64, hex, URL query and JSON builtins, with Go's base64 decoder
├── tokens                  `io.jwt.*`: they decode, verify and sign JSON Web Tokens
├── time                    `time.*`, with Go's time layouts, and the `Clock` of the builtins that read the time
├── cryptography            `crypto.*`: hashes, HMACs, X.509 certificates and private keys
├── graphs                  `walk`, `graph.reachable` and `graph.reachable_paths`
├── graphql                 `graphql.*`, as gqlparser, the GraphQL library of OPA, gives them
│   ├── validation          The validator of query documents: the walker, its events and `Rule`
│   │   └── rules           gqlparser's default rules, which OPA uses
│   │       ├── arguments   The rules for arguments: known names, unique names and required arguments
│   │       ├── directives  The rules for directives: known directives, and one directive at each location
│   │       ├── fields      The rules for fields: fields of the type, leaf fields and the introspection depth
│   │       ├── fragments   The rules for fragments: known, unique, used and possible fragments, and no cycles
│   │       ├── operations  The rules for operations: a known root type, unique names and subscriptions
│   │       ├── overlaps    The rule that fields with the same response name must merge
│   │       ├── types       The rule that the schema must define each type of a document
│   │       ├── values      The rules for values: the correct type, and unique names of input fields
│   │       └── variables   The rules for variables: defined, used, unique and in allowed positions
│   ├── schema              `Schema` and gqlparser's prelude of built-in types and directives
│   │   └── validation      The checks that make a `Schema` from a schema document
│   ├── parser              The lexer and the parser of query documents and schema documents
│   ├── objects             The AST objects of OPA: the JSON form of the documents, in the two directions
│   ├── errors              `GraphQLError`: an error with gqlparser's message and positions
│   └── ast                 The nodes of query and schema documents: definitions, selections, types and values
├── providers               `providers.aws.sign_req`, with AWS Signature Version 4
├── net                     The IP address and CIDR builtins, with the semantics of Go's `net` package
├── uri                     `uri.parse` and `uri.is_valid`
├── uuid                    `uuid.parse`
├── semver                  `semver.is_valid` and `semver.compare`
├── rego                    `rego.parse_module`, and the fallbacks of `rego.metadata.*`
├── tracing                 `trace`, which has no effect
├── http                    The check of the request object of `http.send`, for the modules that send requests
├── keys                    PEM keys, JWKs as jwx reads them, and the keys of Go, for tokens and X.509
├── go                      Ports of Go: `big.Float`, `fmt`, `strconv`, `text/template` and `net/url`
│   ├── x509                Ports of crypto/x509: names, public keys, algorithms and certificate requests
│   │   ├── certificates    Certificates as crypto/x509 parses them, with their extensions and policies
│   │   └── verification    `Certificate.Verify`: the pool, the chains, the signatures, the host names and the policies
│   │       └── constraints The name constraints of a chain, as Go's `constraints.go` checks them
│   ├── asn1                A port of Go's `encoding/asn1`: a DER reader, fields, strings and times
│   ├── net                 IP addresses as Go's `net` package parses them
│   ├── fastjson            A port of the parser of valyala/fastjson, which the JWT library of OPA uses
│   ├── globintersection    A port of glob-intersection, for `regex.globs_match`
│   ├── time                Go's `time`: the layouts, `Parse`, `Format`, `AddDate` and `ParseDuration`
│   └── zoneinfo            `TimeZones`, and the zones that need no time zone data: UTC and fixed offsets
└── codepoints              The code points of a string, to count and index a string as OPA does
```

[`builtins/stdlib-provided`](builtins/stdlib-provided/README.md): the provided builtins of OPA's library.
```text
rego4k.provided             `Builtins.Provided.stdlib`: the provided builtins, in the order of the OPA policy reference
├── time                    The builtins that read the clock, with the time of the query and the time zone data
├── opa                     `opa.runtime`, which gives the runtime value of `Rego`
└── go.zoneinfo             The time zone data: the zones of the JVM, `Local` and Go's zone abbreviations
```

[`builtins/stdlib-impure`](builtins/stdlib-impure/README.md): the impure builtins of OPA's library.
```text
rego4k.impure               `Builtins.Impure.stdlib`: the impure builtins, in the order of the OPA policy reference
├── numbers                 `rand.intn`
├── tokens                  `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`, also with `ES*` and `PS*`
├── http                    `http.send`, with `java.net.http`
├── net                     `net.lookup_ip_addr`, with the DNS of the host
└── uuid                    `uuid.rfc4122`
```

[`builtins/yaml`](builtins/yaml/README.md): the `yaml.*` builtins, with snakeyaml.
```text
rego4k.yaml                 `Builtins.yaml`: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`
├── encoding                The YAML text of a value, as go-yaml's encoder writes it
├── decoding                The Go value of a document, as go-yaml decodes it, and its JSON value as OPA gives it
├── nodes                   The node tree of a YAML document, with the checks and the errors of libyaml
├── scalars                 The tags and the values of scalars, and the YAML timestamps
└── golang                  `GoValue`, and Go's text of floats and of values in Go syntax
```

[`builtins/re2`](builtins/re2/README.md): the regex engine of OPA, RE2.
```text
rego4k.re2                  `Re2Engine`: the regex engine of OPA with re2j, and the limits of Go's regex parser
```

[`builtins/http4k-send`](builtins/http4k-send/README.md): `http.send` on an http4k `HttpHandler`.
```text
rego4k.httpsend             `Builtins.httpSend`: the `http.send` builtin on an `HttpHandler`
├── exchanges               `http.send` as OPA does it: the request, retries, redirects, the cache and errors
└── go                      Ports of Go that only `http.send` uses: the names of headers and media types
```

[`bundles/core`](bundles/core/README.md): OPA bundles: read, write, shake and hash.
```text
rego4k.bundles              `Bundle`: the modules, the data files and the manifest of one deployment
├── shaking                 `Bundle.shake`: a bundle with only the rules and the data that the entrypoints reach
│   ├── modules             The source text of a module with only the kept rules and their `# METADATA` blocks
│   ├── datafiles           A data file with only the kept data, as JSON or YAML
│   └── dryruns             `Bundle.shakeDryRun`: the lines of each file that tree shaking keeps, deletes and adds
├── hashing                 `Bundle.hash`: the SHA-256 hash of the files of a bundle
├── files                   The files of a bundle: data files, the manifest, the roots and `policy.wasm`
├── archives                The stored form of a bundle: a `.tar.gz` file or a directory
├── gojson                  JSON as Go's `encoding/json` reads it into a struct
└── errors                  `BundleException`
```

[`bundles/signing`](bundles/signing/README.md): sign and verify a bundle, as OPA does.
```text
rego4k.bundles.signing      `SignedBundle.read` and `Bundle.writeSigned`: verify and sign a bundle
├── jwt                     OPA's default signer and verifier: one JWT in `.signatures.json`
├── config                  The options of OPA: `SigningConfig`, `VerificationConfig`, keys and plugins
└── files                   The digest of each file, the hash algorithms and the patterns of `exclude_files`
```

[`opa/core`](opa/core/README.md): the capabilities of OPA as interfaces, with no engine.
```text
rego4k.opa                  `Toolchain`, `Opa`, `OpaException`, and `WasmModules.rebuiltBy`: new wasm modules for a shaken bundle
└── capabilities            `Evaluation`, `Checking`, `Formatting`, `Parsing`, `BundleBuilding`, `WasmBuilding`, `PartialEvaluation` and `Testing`
```

[`opa/command-line`](opa/command-line/README.md): the `Opa` that runs the `opa` binary.
```text
rego4k.opa.commandline      `Opa.cli()` and `CommandLineOpa`: each capability with one `opa` command in a temporary directory
```

[`opa/server`](opa/server/README.md): the capabilities of OPA's REST API, through an http4k `HttpHandler`.
```text
rego4k.opa.server           `OpaServer`, `BundleActivation`, `PolicyApiActivation` and `OpaHttp`: the Query, Data, Compile and Policy APIs
```

[`opa/embedded`](opa/embedded/README.md): the `Toolchain` with rego4k in the process.
```text
rego4k.opa.embedded         `Toolchain.embedded(rego)` and `EmbeddedToolchain`: evaluation, checking, formatting, parsing and bundle building
```

[`testing/core`](testing/core/README.md): run the Rego tests of policies, as `opa test` does.
```text
rego4k.testing              `TestRunner`, `TestResult`, `Outcome` and `TestCase`: the outcome of each test rule and each test case
├── rules                   `TestRules`: the test rules of the modules, with the new names and the test cases of OPA's runner
├── reports                 `PrettyReport`: the text of `opa test` and `opa test -v`, with Go's durations
└── files                   `PolicyFiles`: the files of `opa test <path>` and of `opa test --bundle <path>`
```

[`testing/junit`](testing/junit/README.md): the Rego tests as JUnit 5 dynamic tests and a JUnit Platform `TestEngine`.
```text
rego4k.testing.junit        `RegoTestSuite`, `RegoTestFailureHandler` and `RegoTests.junit`: suite interface, failure hook and JUnit 5 dynamic tests
└── engine                  `RegoTestEngine`, `SuiteDiscovery`, `SuiteExecution` and descriptors for JUnit Platform
```

[`testing/debugger`](testing/debugger/README.md): opens the time-travelling debugger on a failed Rego test in JUnit.
```text
rego4k.testing.debugger     `RegoTestDebugger`: env-var gated debugger launch on JUnit test failure
```

[`cli/core`](cli/core/README.md): the base of the command line: a command, its flags, and the dispatch to the commands.
```text
rego4k.cli                  `Cli`, `Command` and `Console`: the commands, with OPA's usage errors and exit codes
└── flags                   `Flags` and `Flag`: the flags of a command, read as OPA's library pflag reads them
```

[`cli/opa`](cli/opa/README.md): the commands of `opa` with rego4k: `eval`, `check`, `fmt`, `parse`, `test` and `build`.
```text
rego4k.cli.opa              `opaCommands(rego)`: the commands of `opa` that rego4k shares with OPA
├── eval                    `opa eval`: the results of a query in OPA's formats, with OPA's table for `--format pretty`
├── check                   `opa check`: the errors of the parse and the compile of policy files
├── fmt                     `opa fmt`: the format of files, with `-w`, `-l`, `-d` and `--fail`
├── parse                   `opa parse`: OPA's AST JSON in OPA's order, and the tree of OPA's `ast.Pretty`
├── test                    `opa test`: the Rego tests, with the text and the exit codes of `opa test`
├── builds                  `opa build`: a Rego bundle as a `.tar.gz` file
├── sources                 `PolicySources`: the files of `-d`, `-b` and the paths, as OPA's loader reads them
└── outputs                 `OutputError` and `JsonStruct`: OPA's errors in text and in JSON, and JSON in the order of a struct
```

[`cli/decision-signing`](cli/decision-signing/README.md): the commands that sign, verify and reproduce decisions, and sign inputs.
```text
rego4k.cli.decisionsigning  `decisionSigningCommands(rego)`: `sign-decision`, `verify-decision`, `reproduce-decision` and `sign-input`
├── inclusions              `InclusionFlags`: the flags that allow the values of a signed decision, which commands share
└── keys                    `SigningKeyFlags` and `TrustFlags`: the flags of a signing key and of a trust, which commands share
```

[`cli/shaking`](cli/shaking/README.md): the command of tree shaking.
```text
rego4k.cli.shaking          `shakingCommands(rego)`: `shake`, with its dry run as text and as JSON, and `--wasm` with `opa build`
```

[`cli/server`](cli/server/README.md): the command of the decision server, as `opa run --server`.
```text
rego4k.cli.server           `serverCommands(rego)`: `run --server`, its address, the paths that it serves, and the modules of its flags
```

[`cli/full`](cli/full/README.md): `rego4k`, the command line with the commands of each module of `cli`, in one jar.
```text
rego4k.cli.full             `main`: the commands of each module of `cli`, with OPA's builtins
```

[`signing/utils`](signing/utils/README.md): the cryptography that bundle signing and decision signing share.
```text
rego4k.signing.jws          `Jws`: a JWS in compact form
rego4k.signing.algorithms   `SignatureAlgorithm`: the 13 JWS algorithms of OPA, and the forms of ECDSA signatures
rego4k.signing.keys         The PEM keys that OPA reads, and a minimal DER reader and writer
rego4k.signing.encodings    `CanonicalJson`: the JSON form that the digest of a structured file uses
rego4k.signing.errors       `SigningException`
```

[`signing/verifier`](signing/verifier/README.md): verify a signed decision, with no engine.
```text
rego4k.signing.verifier     `Decision`, `DecisionVerifier`, `Trust`, `Key`, `Principal` and `Query`
├── certificates            `CertificateChain`: the certificate of a key, then the certificates of its authorities
├── envelopes               `Envelope`: a DSSE envelope that signs a payload
├── statements              `Statement`: an in-toto Statement v1 about subjects with SHA-256 digests
├── inputs                  `SignedInput` and `InputClaim`: an input that an upstream system signed
├── inclusions              `IncludedValues`, `Inclusion` and `PolicySource`: the values that a decision can include
├── reads                   `SignedRead`: a read of a lazy input in a decision, with its SHA-256 and its value
├── encodings               `ProvidedJson`: the JSON form of the provided values that a query read
├── bundles                 `BundleName`: the name of a bundle in a server that hosts more than one bundle
└── errors                  `DecisionException`
```

[`signing/signer`](signing/signer/README.md): sign a decision or an input, and reproduce a decision.
```text
rego4k.signing.signer       `Signing`, `SigningSettings`, `DecisionSigner`, `InputSigner`, `SigningKey`, `SignedDecision` and `Decision.reproduce`
└── policies                `CompiledBundle`, `Rego.Policy.decide`, `Bundle.policyHash` and `Bundle.policySource`
```

[`server/core`](server/core/README.md): the base of the decision server: its modules, its bundles and the plumbing of the API.
```text
rego4k.server               `DecisionServer`: one contract with the routes of its `ServerModule`s, with OpenAPI
├── api                     The plumbing of OPA's REST API: the typed lenses, the request bodies and the descriptions of errors
│   └── errors              `ApiError` and its body, with OPA's codes and messages
├── bundles                 `HostedBundles`: the named bundles, their reloads, and the compiled policy and data of each
├── mounts                  `Mount`: a handler below a path of a host application
├── filters                 `RequestSizeLimit`: the filter that rejects a request body above a number of bytes
└── styles                  `Tokens`: the design tokens of the pages of the modules, and the stylesheets of a host after them
```

[`server/policies`](server/policies/README.md): OPA's REST API for the bundles of a decision server.
```text
rego4k.server.opa           `OpaApi`: the module with the Data, Query, Compile and Policy APIs, `/health` and `GET /bundles`
```

[`server/signing`](server/signing/README.md): the signed decisions of the decision server.
```text
rego4k.server.signing       `SignedDecisions`: the module with the signed decisions, and the signer of each bundle
└── inputs                  `SignedInputs` and `SeenIds`: the check of the signed input of a request, and the ids against a replay
```

[`server/debugger`](server/debugger/README.md): a policy debugger in the browser, alone or on the decision server.
```text
rego4k.debugger             `main`: it starts the debugger with the builtins of OPA and a `RegoCache`
├── server                  `Debugger`: the actions of the page, with typed lenses and OpenAPI
├── scripts                 `Script`: the Datastar client with Rocket, and the web components of the pages
├── pages                   `Pages`: the page from the signals and a replay, as models of its parts
├── components              `DebuggerComponents` and `DefaultComponents`: the HTML of each part, and the `PageFrame` around them
├── colours                 `Colours`: the tokens and the parse errors of the Rego and the JSON in the editors
├── models                  The typed models of the parts of the page, with their actions and fields
├── inputs                  `exampleInputs`: the example inputs of the files, from the test rules and the example files
├── catalogs                `BundleCatalog`: the bundles of the application that the page can open
├── signals                 `Signals`: all the state of the page, as Datastar signals, and their files and JSON
├── replays                 `Replay`: an evaluation to a step, with the recorded provided values and impure calls
├── recordings              `Recording` and `Snapshot`: the state of an evaluation, from its trace events
└── tools                   `DebuggerTool`: a tool on the files, the query and the input, with its output below the editors
    └── opa                 `OPA_TOOLS`: the tools of OPA's command line, for example the tests of `opa test`
rego4k.server.debugger      `DebuggerModule`: the debugger below a path of the server, with the bundles as its catalog
```

[`server/shaking`](server/shaking/README.md): the dry run of tree shaking for the bundles of the decision server, as JSON and as a page.
```text
rego4k.server.shaking       `TreeShaking`: the module with the routes of the dry run and the page below a path
├── api                     `DryRunRoutes` and `DryRunBody`: the dry run as JSON, with OpenAPI
└── pages                   `ShakingPage`: the page with the explorer and the code view of the debugger, and its signals
```

[`server/docs`](server/docs/README.md): an HTML page of the OpenAPI descriptions of the decision server.
```text
rego4k.server.docs          `ApiDocs`: the module with the page, and a link to the JSON of each description
├── pages                   The HTML of the page with kotlinx.html, and the `DocsFrame` around it
└── descriptions            `Description`: the operations, parameters, bodies, responses and schemas of an OpenAPI description
```

[`http4k-json`](http4k-json/README.md): the values of http4k JSON nodes.
```text
rego4k.http4k               `Json<NODE>.toValue`, `Json<NODE>.parseValue` and `Json<NODE>.fromValue`
```

[`formatter`](formatter/README.md): a formatter for Rego v1, with the output of `opa fmt`.
```text
rego4k.formatter            `Formatter`: a port of OPA's `format.go`, with the locations of OPA's AST
```

[`server/lsp`](server/lsp/README.md): a language server for Rego.
```text
rego4k.lsp                  `RegoLanguageServer`, its services for text documents and the workspace, and `main`
├── completions             The completion items at a position: names, refs, keywords and builtins
├── renames                 The range and the edits of a rename of a rule, a local var or an import
├── formats                 The edit that formats a document with `rego4k-formatter`
├── hovers                  The hover text of a name: a local var, a path in `data` or a builtin
├── outlines                The outline of a file: its package, its rules and its functions
├── indexes                 `Index`: the definitions and the occurrences of the names of all the modules
├── resolution              The names of one module: definitions, occurrences, targets and scopes
├── diagnostics             The errors of the parser and the compiler for each file, and `Debouncer`
├── keywords                The keywords of Rego v1
└── workspaces              `Workspace`: the Rego files by URI, with their text and their parse
```
