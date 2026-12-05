# Build and contribute

rego4k builds with Gradle and JDK 21. The first release will publish the modules to Maven Central in the group
`dev.rego4k`.

## The parser uses parser4k

The parser uses [parser4k](https://github.com/fork-handles/forkhandles/tree/trunk/parser4k) **combinators**, not a
parser generator such as ANTLR. The grammar is **Kotlin code** that we can read, debug and step through.

If parser4k does not have a feature that we need, we **add the feature to parser4k** and do not work around the gap.

## The file system shows the domain

A reader must see the **concepts** of rego4k from the names of its files and packages, before they read a line of code.

- **`ast/`**, `ast/term/` and `ast/exprkind/` have one file for each AST class. Each class has KDoc with Rego examples
  and the AST that each example gives.
- **`parser/`** has the same structure as `ast/`: the parser for an AST class is in the file with the same name.
- **`compiler/`** has the parts of the compiler:
  - `compiled/`: its output;
  - `resolution/`: names, with the same structure as the AST;
  - `safety/`: the order of the expressions in a body.
- **`evaluator/`** has one file for each part of the evaluator: bodies, terms, documents, rules, calls and
  unification.

## The code must be obviously correct

> "There are two ways of constructing a software design: One way is to make it so simple that there are
> obviously no deficiencies, and the other way is to make it so complicated that there are no obvious
> deficiencies." — C. A. R. Hoare

Much of rego4k was written by **coding agents**. This rule applies to them as much as to people.

The **build enforces** part of it:

- The compiler treats **all warnings as errors**.
- **`verification/unused-code`** reads the bytecode of the whole build. It fails the build if a declaration has no use
  in main code, tests or the benchmark. The Kotlin compiler does not report such declarations.
- A **refactor** of the parser or the compiler must give the same results as the old code. We compare the two on
  thousands of inputs, and include inputs that fail.

**Prose** (KDoc, comments, Markdown, commit messages) is in **Simplified Technical English**. See
[AGENTS.md](AGENTS.md). The pages of this site have [a voice of their own](site/content/VOICE.md).

## Build

```sh
./gradlew check       # the tests (with the conformance suite), the warnings, and the unused-code check
./gradlew bench       # the benchmark; then build/bench/report.html
./gradlew benchGate   # the benchmark thresholds on every 10th case (about 6 minutes)
./gradlew pitest      # the mutation testing (slow); -Pmutate=rego4k.values.* for one package
```

The build needs **JDK 21**. `settings.gradle.kts` finds the **modules**: each directory with a `build.gradle.kts` is a
module.

The **convention plugins** in `gradle/plugins` hold all the configuration that two or more modules share. Thus most
module build files hold only dependencies. Configuration that only one module needs is in the build file of that
module.

### `just`

The **`justfile`** at the root holds the commands that we use most. Install [`just`](https://github.com/casey/just),
for example with `brew install just`, and run `just` to see the list. Each recipe runs `./gradlew` and needs only
JDK 21.

```sh
just demo              # the demo server with 5 policies and their examples: http://localhost:8181
just demo-image        # the image of the demo for Heroku, with Jib
just demo-debugger     # the debugger with its example policy, in your browser
just server ./bundle   # rego4k run --server on a bundle, with the debugger and without signed decisions
just lsp               # install the language server, and print the path of its start script
just cli               # build rego4k's command line, and print the path of its start script
just test-rego ./policies  # the Rego tests of the policies, as `opa test ./policies` runs them
just check             # ./gradlew check
just fuzz              # the fuzz gate; it downloads opa if .bench-tools has none
just bench             # the benchmark
```

## Publishing

Nothing is on **Maven Central** yet. The first release will put the modules there.

**Coordinates.** Each module in `modules` has the coordinates `dev.rego4k:rego4k-<module>:<version>`. The demo
(`demo/`) is an application, not a library, so it is not published.

**`gradle.properties`** holds the group (`group`) and the version (`version`). The group is the domain `rego4k.dev`,
in reverse order.

A module publishes these files:

- its **jar**;
- a **sources jar**;
- an **empty Javadoc jar**. Maven Central accepts an empty Javadoc jar;
- a **POM**. Its description is the first sentence of the README of the module;
- the **Gradle module metadata**.

The **BOM** [`rego4k-bom`](/docs/modules/#rego4k-bom) names each module. The convention plugin **`published`** makes the
publications.

To make the artifacts in a **local Maven repository**, run this command:

```sh
./gradlew publishToMavenLocal -Dmaven.repo.local=/path/to/repository
```

**Signing.** The build signs the publications only if the Gradle property `signingInMemoryKey` is set. The value is
an ASCII-armored PGP secret key. `signingInMemoryKeyPassword` is the password of the key.

A **CI job** gives them as the environment variables `ORG_GRADLE_PROJECT_signingInMemoryKey` and
`ORG_GRADLE_PROJECT_signingInMemoryKeyPassword`. Without a key, the build does not sign.

### The upload to the Central Portal

The Gradle plugin [nmcp](https://github.com/GradleUp/nmcp) uploads the modules to the **Central Portal**
(`central.sonatype.com`) with its Publisher API. `published` applies `com.gradleup.nmcp` to each module and to the BOM.

The BOM applies **`com.gradleup.nmcp.aggregation`**. It collects the BOM and each module that it names into one
**deployment**:

- **`./gradlew :bom:nmcpZipAggregation`** writes the deployment to `nmcp/zip/aggregation.zip` in the build directory
  of the BOM. It does not upload it.
- **`./gradlew :bom:nmcpPublishAggregationToCentralPortal`** uploads the deployment. It reads the user token of the
  Portal from the environment variables `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`. The other tasks need
  no token.

The Portal **validates** the deployment, but it does not publish it (`USER_MANAGED`). A **person** examines the
deployment in the Portal and publishes it. If nobody publishes a deployment, a person can drop it in the Portal.

### The version of a release

Each release has a **tag** `v<major>.<minor>.<patch>`, for example `v0.1.0`. The workflow `release` finds the highest
tag and increments the part that you choose: `patch`, `minor` or `major`. Without a tag, the workflow increments `0.0.0`: the first `patch` release is `0.0.1`.

The build gets the **version** on the command line, for example `-Pversion=0.1.0`. The other builds use
`0.1.0-SNAPSHOT` from `gradle.properties`, and nobody changes it after a release.

### Release

The workflow **`release`** (`.github/workflows/release.yml`) runs only by hand, on `main`. It runs
`./gradlew check fuzzGate`. Then it builds and signs the modules with the new version. It attests the build provenance
of each file (see [Verify a jar](#verify-a-jar)), and uploads the files. If the upload succeeds, it pushes the tag of
the version.

It needs these **secrets** of the repository:

- **`MAVEN_CENTRAL_USERNAME`** and **`MAVEN_CENTRAL_PASSWORD`**: a user token of the Central Portal.
- **`SIGNING_KEY`**: the ASCII-armored PGP secret key. Its public key is on `keys.openpgp.org`, because Maven Central
  verifies the signatures with it.
- **`SIGNING_KEY_PASSWORD`**: the password of the key.

If a secret is missing, the job fails before the checks. To release, do these steps:

1. In GitHub, open Actions > release > Run workflow. Choose `patch`, `minor` or `major`, and click "Run workflow".
2. Wait for the workflow `release`. The upload task waits until the Portal validates the deployment. The summary of
   the run gives the version.
3. In the Central Portal, open "Publish" (the deployments). Examine the files and the checks of the new deployment.
4. Click "Publish". The files are on Maven Central after approximately 10 to 30 minutes.
5. Change the text that says that nothing is on Maven Central: `site/content/home/release.md`, "Get started" in the
   root `README.md`, `modules/bom/README.md` and the start of this section. Give the real version. Do this only after
   the first release.

If you **drop a deployment** in the Portal, its tag stays. The next release then increments that tag.

### Verify a jar

**Provenance.** The workflow `release` makes a GitHub **artifact attestation** for each jar, sources jar, Javadoc jar,
POM and Gradle module file of a release. The attestation is a statement of
[SLSA v1 provenance](https://slsa.dev/spec/v1.0/provenance) that [Sigstore](https://www.sigstore.dev/) signs. It
names the repository, the workflow, the commit and the run that built the file. To verify a jar from Maven Central,
run these commands:

```sh
curl -sO https://repo1.maven.org/maven2/dev/rego4k/rego4k-core/<version>/rego4k-core-<version>.jar
gh attestation verify rego4k-core-<version>.jar --repo rego4k/rego4k
```

The workflow runs on a runner that GitHub hosts, and GitHub signs the provenance. This gives
[SLSA Build Level 2](https://slsa.dev/spec/v1.0/levels). Level 3 needs a build in a reusable workflow that the steps
of the caller cannot change. The release does not do that yet.

**Reproducible jars.** Two builds of the same commit write the same bytes, in any directory. The convention plugin
`published` gives each entry of an archive a fixed time, and the entries a fixed order. To build a release again and
compare it with Maven Central, run the workflow **`reproduce`** (`.github/workflows/reproduce.yml`) with the tag of
the release. It builds the tag, downloads each jar, POM and module file from Maven Central, and compares the SHA-256 of
each pair. It fails and names the file if a file is different. It does not compare the PGP signatures, because a
signature holds the time when it was made.

## Licence

rego4k is under the **Apache License, Version 2.0**. See [`LICENSE`](LICENSE).

## Lazy input and data, with a record of the reads

This is the **specification** of an idea. It is not implemented yet. The backlog in `HANDOFF.md` has the plan in steps.

### The goals

The owner wants four results from one mechanism:

1. **Skip costly reads.** The application fetches a field of the input or the data only when the policy reads it. An
   example is a field that needs a call to a database.
2. **A dirty check.** An application keeps a decision. It evaluates the decision again only when a value that the
   policy read changes. A signals library such as [alien-signals](https://github.com/stackblitz/alien-signals) does the
   same for a computed value.
3. **Audit and provenance.** A decision shows the paths of the input and the data that it depended on. A signed
   decision holds them.
4. **A debugger view.** The debugger and the demo highlight the parts of the input that the policy touched.

The mechanism is a **lazy value**: an `Obj` that gets its keys and values from a **source** only when a caller reads
them. Each read goes into a **record of the reads**.

### The spike

A spike on 2026-12-04 tested the design. The patch is in `/workspace/.scratch/lazy-input-spike.patch` on the
development machine. It added a lazy `Obj`, a resolver and a record to core, and three tests:

- **The conformance suite, lazy.** Each case of OPA's suite and of rego4k ran with the input and the data as lazy
  values. Each result was the same as with plain values.
- **The record is sufficient.** Each case ran a third time, with an input and data that keep only the parts that the
  record names. The test removed each unread key. If the policy read the keys or the size of the object, the test
  changed the value of the key. Each outcome was the same as with the full input and data.
- **The precision.** 26 expressions ran on an input with 1000 users, and the test printed the record of each.

These are the records of the third test. "Fetches" is the number of calls of the resolver.

| Expression | The record | Fetches |
|---|---|---|
| `input.user.name == "alice"` | `user` (type), `user.name` (value) | 3 |
| `count(input.user)` | `user` (size) | 2 |
| `object.keys(input.user)` | `user` (keys) | 2 |
| `object.get(input, ["user", "address", "city"], "")` | `user`, `user.address` (type), `user.address.city` (value) | 4 |
| `is_object(input.user)`, `type_name(input.user)` | `user` (type) | 2 |
| `input.user == {"name": "bob"}` | `user` (keys), `user.address` (type) | 3 |
| `input.user == input.user` | `user` (type) | 2 |
| `object.filter(input.user, ["name"])` | `user` (keys), `user.name` (value) | 3 |
| `object.union(input.user, {"z": 1}).name` | `user` (keys), `user.name` (value), `user.z` (absent) | 4 |
| `json.marshal(input.user)`, `walk(input.user, ...)` | each part of `user` | 9 |
| `[k \| some k, v in input.users; v.admin]` (1000 users) | `users` (keys), each user (type), each `admin` (value) | 2002 |
| `f(input.user)` with `f(u) := u.name` | `user` (type), `user.name` (value) | 3 |
| three rules on `input.method` (the rule index) | `method` (value) | 2 |
| `not input.token` | `token` (absent) | 2 |

In the row with 1000 users, the policy did not fetch the 1000 `bio` fields of 100 characters.

### The decision: precision at each access

The owner asked for a spike of **precision for each builtin**: each builtin says what it reads. If that was too
complicated, the alternative was to record a subtree as read in full.

**The decision is a third form: precision at each access of a value.** No builtin declares what it reads. The lazy
object records a read in the method that a caller uses:

| Method of `Obj` | The read |
|---|---|
| `get(key)`, `contains(key)` | the child: its value if it is not an object, its type if it is an object, or its absence |
| `size`, `isEmpty()` | the size |
| `keys` | the keys |
| `entries` | the keys. Each entry reads its child only when a caller reads the value of the entry. |
| `equals`, `compareTo` | the keys and children that the comparison needs, until the first difference |
| `hashCode` | each part (see "Hashes" below) |

Thus a builtin gets the precision of the methods that it calls:

- `count` reads the size, and `object.keys` reads the keys, with no change to the builtins.
- `json.marshal` and `walk` read the whole value, because they need it.
- A builtin that copies an object, for example `object.remove`, reads each value that it copies.

The evidence:

- The 10 builtins of the table gave the precision that the owner listed, with no change to a builtin.
- A declaration for each builtin would need a description of the reads for each of approximately 200 builtins. A wrong
  description makes the record incomplete, and nothing would find the fault. With precision at each access, a builtin
  cannot read a part without a record of it.
- A subtree read in full loses most of the precision. For example, `count(input.user)` would read each field of the
  user, and `some k, v in input.users` would read each user in full.

**Arrays.** The spike made only objects lazy. An array was a complete value. The specification adds a lazy array with
the same rules: `size`, and `get(i)` for an item. `Arr.items` is a `List`, so a lazy array gives a `List` that records
`size` and `get`.

### Hashes

`Obj`, `Arr` and `SetV` compute their hash in the constructor. Thus they need no recursion for a deep value. A
container that holds a lazy value would read the whole lazy value in its constructor. For example,
`[u | some u in input.users]` would read each user in full.

The spike adds **`deferred`** to `Value`. It is true for a lazy value and for a container that holds one. A deferred
container computes its hash only when a caller asks for it. `equals` compares the hashes first only if the two values
are not deferred.

The evaluator puts the args of a function call in the key of a cache, and a key needs a hash. Thus `f(input.user)` read
the whole user. The spike uses the **identity** of a lazy arg in the key. A second call with the same lazy object finds
the cache entry. A call with an equal plain value does not, and the evaluator evaluates the function again.

### The concepts

- **Source.** The base layer. It finds the node at a path. It is the most generic layer: each other form of a source is
  sugar over it.
- **Node.** What a source finds at a path: a complete value, an object with its keys, or an array with its size. A lazy
  object reads each child with a new call of the source.
- **Lazy value.** An `Obj` or an `Arr` over a source. It keeps each node that it read. Thus one evaluation sees one
  snapshot of the source, even if the source changes during the evaluation.
- **Read.** One entry of the record: the root (`input` or `data`), the path, the aspect, and the value that the read
  gave.
- **Aspect.** The part of a node that the evaluation read: `absent`, `type`, `size`, `keys` or `value`.
- **Record of the reads.** All the reads of one evaluation. A **recorder** collects them. The record is an object in the
  code. The application decides what to do with it: keep it, log it, hash it or sign it.
- **Mount.** A source at a path of `data`, for example `data.external.users`.
- **Error handling.** A decorator of a source that gives a node when the source fails.

### The API

The code blocks of this specification are sketches in Kotlin. The code does not exist yet, so the blocks are text. The base
layer:

```text
/** Finds the node at a path of a document. A call can block. */
fun interface Source {
    /**
     * The node at [path], or null if the document has no value there. JSON `null` is `Node.Complete(Null)`.
     * A failure is a `SourceException`, and the query stops with the error code `source_error`.
     */
    fun node(path: List<Value>): Node?
}

sealed interface Node {
    /** The whole value at the path. */
    class Complete(val value: Value) : Node
    /** An object. A lazy object reads each child with `Source.node(path + key)`. */
    class Object(val keys: () -> Set<Value>) : Node
    /** An array. A lazy array reads each item with `Source.node(path + Num(i))`. */
    class Array(val size: () -> Int) : Node
}

/** Collects the reads of lazy values. `ReadRecorder.NONE` keeps nothing. */
fun interface ReadRecorder {
    fun read(read: Read)
}

/**
 * A read: the root (`input` or `data`), the path, the aspect, and the [value] that the read gave (see "The record").
 * [recovered] is true if an error handling of the source gave the node (see "Errors of a source").
 */
data class Read(val root: String, val path: List<Value>, val aspect: Aspect, val value: Value?, val recovered: Boolean)

/** The reads of one evaluation. It is the default recorder. */
class ReadRecord : ReadRecorder {
    val reads: List<Read>
    /** The reads without the reads that other reads cover, for example a type read below a value read. */
    fun compact(): List<Read>
}

/** The lazy value of [source] at its root, or null if the source has no value there. */
fun LazyValue.of(source: Source, root: String, recorder: ReadRecorder): Value?
```

Absence, null and errors:

- **Absence** is a `null` node. The record keeps an `absent` read, because `not input.token` depends on it.
- **JSON `null`** is a complete node with the value `Null`.
- **An error** of a source stops the query with the error code `source_error`. It is never undefined, even without
  strict errors. If a read error made a ref undefined, `not input.blocked` would allow a request when the source fails.
  An application that wants another behaviour says so with an error handling (see below).

**Errors of a source.** An error handling is a decorator of a `Source`, as rule 7 of `AGENTS.md` asks. It gets each
error of the source, and gives a node, or throws the error again:

```text
/** Gives the node at [path] when the source fails with [error], or throws [error] again. */
fun interface ErrorHandling {
    fun node(path: List<Value>, error: SourceException): Node?

    companion object {
        /** Throws the error again. The query stops with `source_error`. It is the default. */
        val FAIL: ErrorHandling
        /** The node of [value]. */
        fun default(value: Value): ErrorHandling
        /** No node: the path is absent. */
        val ABSENT: ErrorHandling
        /** The node of [fallback] at the same path. An error of [fallback] stops the query. */
        fun fallback(fallback: Source): ErrorHandling
        /** The handling of the longest path of [paths] that starts [path], or [otherwise]. */
        fun byPath(paths: Map<List<Value>, ErrorHandling>, otherwise: ErrorHandling = FAIL): ErrorHandling
    }
}

/** The source [source], with [handling] for its errors. */
class HandledSource(val source: Source, val handling: ErrorHandling) : Source

/** Sugar: the source with [handling] for its errors. */
fun Source.onError(handling: ErrorHandling): Source = HandledSource(this, handling)

val users = directory.onError(ErrorHandling.byPath(mapOf(listOf(Str("manager")) to ErrorHandling.ABSENT)))
```

- The handling is a part of the source, so it can be different for each source and for each path.
- A read that a handling gave goes into the record with `recovered = true`. Thus an audit shows that a decision used a
  default value.
- The lazy value keeps the node that the handling gave, as it keeps each other node.

**Blocking.** A call of a source can block. The evaluator runs on its own trampoline, not on a coroutine dispatcher, so
a source cannot suspend. On JDK 21, an application can evaluate on a virtual thread, and then a blocked read is cheap.
A later step can add a **prefetch**: the compiler knows the ground refs of a policy, for example `input.user.roles`. A
source can fetch them in parallel before the evaluation starts.

**The query API.** `Prepared` gets an overload that takes sources and gives the record with the result:

```text
val record = ReadRecord()
val solutions = prepared.eval(input = LazyValue.of(userSource, "input", record))
// or, as sugar:
val recorded: Recorded = prepared.evalRecorded(input = userSource, data = externalData)
recorded.solutions
recorded.reads
```

**Mounts in `data`.** A source can be at a path of `data`, as a bundle has its roots:

```text
val recorded = prepared.evalRecorded(input = requestSource, data = baseData, mounts = mapOf(listOf("external", "users") to userDirectory))
```

- The reads of a mount have the root `data` and the full path, for example `["external", "users", "alice", "roles"]`.
- A mount must not have a rule at its path or below it, and it must not have base data there. If it has, `prepare`
  fails. Thus the evaluator never merges a mount with the documents of the rules (see "Data" below).
- Two mounts must not have paths that start one with the other.

The record **closes after the output**. If the output holds a lazy value, `evalRecorded` reads the output in full
before it closes the record. The spike found this: in 8 cases of the suite the output held a part of the input or the data, for
example `x := input`.

### The builders

The builders are sugar over `Source`. They have three forms: Kotlin objects, raw values and JSON. All the forms can be
in one document.

**Kotlin objects, with a builder in the style of Kondor.** A property of the builder names a key of the object. The builder calls the
getter only when the policy reads the key:

```text
object UserSource : ObjectSource<User>() {
    val name by str(User::name)
    val roles by list(User::roles)
    val address by obj(User::address, AddressSource)
    // The fetch runs only if the policy reads input.user.manager.
    val manager by obj({ directory.manager(it.id) }, UserSource)
}

object RequestSource : ObjectSource<Request>() {
    val method by str { it.method.name }
    val user by obj({ users.load(it.userId) }, UserSource)
}

val input = RequestSource.of(request)
```

The keys of an `ObjectSource` are the names of its properties. Thus a read of the keys or the size fetches nothing.
`optional(...)` gives an absent key for a Kotlin `null`, and `nullable(...)` gives JSON `null`.

**Raw values.** A key can give a `Value`, or Kotlin data for `Value.of`, with no JSON step:

```text
val input = Sources.obj {
    "method" to request.method.name
    "claims" lazy { Value.of(jwt.claims) }
}
```

**JSON, with the converters of the application.** An application often has a JSON converter for its data classes
already: http4k `AutoMarshalling` (Jackson, Gson, Moshi), or a Kondor converter. The JSON form uses it, so the
application does not write a builder for each class:

```text
val json = JsonSources(Jackson)              // in rego4k-http4k-json; any http4k Json<NODE>
val input = Sources.obj {
    "method" to request.method.name
    "user" lazy json { users.load(id) }      // the converter runs only if the policy reads input.user
    "order" lazy json(JOrder) { orders.load(orderId) }  // a Kondor converter
}
val whole = json.of(order)                   // a lazy value over the JSON tree of one object
```

- **The boundary of the laziness is one path of the builder.** The builder fetches the object of a path only when the
  policy reads the path. Then it converts the whole object with the converter of the application.
- The conversion of the JSON tree to values is lazy. A JSON object is a `Node.Object`, and its children become values
  only when the policy reads them. Thus the record has the precision of the JSON tree, but each getter of the object
  runs.
- To fetch a part of an object only when the policy reads it, give that part its own path in the builder.

The JSON form does not change the base layer: a JSON tree is one more implementation of `Source`.

### The record

The record is an object in the code: a list of `Read`. Each read holds the value that it gave, not a hash. The
application decides what to do with the record, for example to keep it, log it, hash it or sign it. A hash, with a salt
or without one, is a step of the serialization. The signing module does it (see "Signed decisions"), or the
application does it.

The value of a read depends on its aspect:

| Aspect | The value |
|---|---|
| `value` | the value at the path, for example `Str("alice")`. It is a complete value: a scalar or a complete array. |
| `keys` | a `SetV` of the keys of the object |
| `size` | a `Num` with the number of keys or items |
| `type` | a `Str` with the type name, as `type_name` gives it, for example `"object"` |
| `absent` | `null` |

A lazy object is never the value of a read. A read of a whole lazy object gives a `keys` read and a read for each
child.

**The cost in memory.** The record keeps a reference to each value that it holds. It does not copy a value, but it
keeps the value after the evaluation. Thus the record of a query that reads the whole input holds the whole input. A
`keys` read holds a set of keys, and the other partial reads hold one small value. An application that keeps many
records, for example for the dirty check, can keep a digest of each value instead (see "The dirty check").

A serialization of the record to JSON can give the value or its hash. An example with the values:

```json
{"reads": [
  {"root": "input", "path": ["user", "name"], "aspect": "value", "value": "alice"},
  {"root": "input", "path": ["user"], "aspect": "keys", "value": ["address", "name", "roles"]},
  {"root": "input", "path": ["users"], "aspect": "size", "value": 1000},
  {"root": "input", "path": ["token"], "aspect": "absent"},
  {"root": "data", "path": ["external", "users", "alice", "roles"], "aspect": "value", "value": ["admin"], "recovered": true}
]}
```

- A path is a JSON array of keys, so a key can hold a dot.
- The compact form removes a read that another read covers: a read below a `value` read, a `type` read at a path that
  has another read, and a `size` read at a path that has a `keys` read.

### How each part of the evaluator interacts

- **Refs.** `walkPath` indexes with `Value.index`, so a ref reads each key on its path and nothing more. A pattern, for
  example `input.users[k]`, reads the keys, and each child that the body reads.
- **Local vars.** `y := input.user; y.name` reads `user` (type) and `user.name`. The var holds the lazy object.
- **The rule cache.** The cache of one query keeps the value of a rule. A read happens one time, the first time that a
  rule reads the path, and the lazy object keeps the node. The cache of a function uses the identity of a lazy arg (see
  "Hashes").
- **The rule index.** The index reads the values at its refs, for example `input.method`, before it selects the rules.
  It records these reads. OPA's index reads them too, so the record says what the decision depended on.
- **`with`.** `with input.user.name as "bob"` makes a lazy object with an override of the key. A read of an overridden
  key gives the override and records nothing. A read of the keys records the keys of the source. `with input as {...}`
  replaces the whole input, so the expression records nothing from the source.
- **Whole-value builtins.** They read each part through the methods of `Obj`, so the record has each part. The compact
  form keeps them as one read for each leaf. A later step can collapse a whole object into one `value` read.
- **Comprehensions and sets.** A deferred container does not read its elements to compute a hash. A set sorts its
  elements, so it reads each element until the comparison finds a difference.
- **Data.** A mount is a lazy value at a path of `data`. The evaluator merges the base data with the documents of
  the rules at a path where both exist, and the merge reads the keys of the base data there. A mount has no rule at its
  path or below it, so the evaluator never merges it, and its record is precise. A ref above a mount, for example
  `data.external`, gives an object that holds the lazy value of the mount. A whole lazy data document at the root
  `data` is also possible, but the merge with the rules reads its keys.
- **The output.** The output can hold a lazy value. The record closes after the output (see "The query API").
- **A tracer.** The tracer formats values in its events. Thus a traced evaluation reads more than an evaluation without
  a tracer. The record of the debugger comes from an evaluation without a tracer.

### The dirty check

A decision keeps its record. The dirty check has two phases, as alien-signals has:

1. **Push.** The source says which paths changed. A decision is perhaps dirty if a path of a read starts with a changed
   path, or if a changed path starts with the path of a read. A change below a `keys` or `size` read counts only if it
   adds or removes a key.
2. **Pull.** For a decision that is perhaps dirty, the check reads each path of the record again, and compares the
   value of each read with the value in the record. If all the values are the same, the decision is clean. If not, the
   application evaluates it again.

```text
interface DirtyCheck {
    /** True if [record] has a read that [changed] can affect. It reads nothing. */
    fun affected(record: ReadRecord, changed: List<Pair<String, List<Value>>>): Boolean
    /** True if a read of [record] gives another value from [sources] now. */
    fun dirty(record: ReadRecord, sources: Map<String, Source>): Boolean
}
```

To keep less memory, an application can keep `record.digests(digest)`: the same reads with a digest of each value. The
pull phase then compares the digests.

The pull phase finds a value that changed and then changed back. Then the decision stays clean, as in alien-signals.

The record does not cover all the facts of a decision. A decision is always dirty in these conditions:

- The policy or a plain (not lazy) data document changed.
- The query read a provided value, for example the time of `time.now_ns`, unless the application gives the same value
  again.
- The query called an impure builtin. A record of the call does not say that a new call gives the same result.

### Signed decisions

A signed decision (see "A signed decision" in `modules/signing/verifier/README.md`) has the subject `input` with the
SHA-256 of the canonical JSON of the whole input. A lazy input has no whole value. To compute the hash would read the
whole input, and then the first goal fails.

Version 2 of the format (`https://rego4k.dev/decision/v2`) can already include the values of the input, the data
and the policy source, next to their SHA-256 (see [The values of a signed decision](/docs/signing/#the-values-of-a-signed-decision)).
A decision server allows each value with an option: `allowInputInAttestations`, `dangerouslyAllowPolicyInAttestations`
and `dangerouslyAllowDataInAttestations`. A request selects the values with the query parameter `include`.

Nothing uses rego4k in production yet, so the format changes with no compatibility. The predicate type becomes
`https://rego4k.dev/decision/v3`, and `decision/v2` is removed. The signer writes only `v3`, and the verifier reads only
`v3`. The predicate type keeps a version for the next change.

The changes of the format:

- The predicate gets the field `reads`: the compact record. The signer serializes each read with the root, the path and
  the aspect. `recovered` is in it if it is true.
- The values of the reads use the options of version 2. By default, each read has the SHA-256 of the canonical JSON
  (`CanonicalJson`) of its value. If the decision includes the input, each read of the input also has its value. If
  it includes the data, each read of `data` (a mount too) has its value. An `absent` read has neither. The options
  and their names do not change, and `dangerouslyAllowDataInAttestations` still guards the data.
- With a lazy input or a mount, the included `input` and `data` hold only the paths that the policy read, not the
  whole document. The plain part of `data` stays whole, as in version 2.
- The subject has the name `input` and the digest of the whole input when the input is a plain value, for example a
  signed input. The subject has the name `reads` and the digest of the canonical JSON of the serialized `reads` when the
  input is lazy. The name of the subject says what the digest means.
- The digest of `data` covers the plain data. The reads of a mount are in `reads`.

**A digest does not hide a value.** The digest of a value with few possible values, for example `true` or a role, does
not hide the value. A reader can compute the digests of all the candidates. The record holds the values, so the
application decides what the signer writes: digests, values, or no reads. A digest of a read of the data has the same
risk as the value for such a value, so the docs of `dangerouslyAllowDataInAttestations` must say it.

**Reproduce a decision.** The owner decided this on 2026-12-04: yes, a decision with the values of its reads
reproduces itself. Version 2 already does this for a decision that includes its whole input, data and policy source.
With reads, `Decision.reproduce` builds a **partial input** from the values of the reads: the parts of the input that
the record names. The spike showed that each case of the suite gives the same outcome with such an input. For an
unread value whose key the policy read, the partial input needs a key with a placeholder value. `reproduce-decision`
then needs no `-i`. A decision with only the digests of its reads still needs the input from the caller.

### The record of impure calls

A policy can call `http.send`, `rand.intn` or `uuid.rfc4122`. Each result is one more thing that the decision depended on,
next to the reads. If the decision has the results, it can be reproduced. OPA does this in its decision logs with
`nd_builtin_cache`. **Impure** then means that a call reaches outside the query. It doesn't mean that nobody can give its
result again.

`ImpureCalls` already makes each impure call of a query, and the debugger records and replays with it. The record is
two more implementations:

```text
/** One call: the builtin, the parts of the args that the record may hold, and what the call gave. */
data class RecordedCall(val builtin: String, val args: List<Value>, val outcome: Outcome)
sealed interface Outcome { Result(value), Undefined, Failed }

/** What a record may hold of the calls of one builtin. The policy gets the same result as the record. */
interface CallFilter {
    fun args(args: List<Value>): List<Value>
    fun result(result: Value): Value
}

class CallRecorder(filters: CallFilters) : ImpureCalls   // calls the builtin, and records the call
class CallReplay(calls: List<RecordedCall>, filters: CallFilters) : ImpureCalls   // never calls the builtin
```

**The record is an allowlist.** A filter names what the record may hold. Everything else stays out, including a field
that a later version adds. A builtin with no filter isn't recorded, and the decision is then not reproducible.

| Builtin | Args in the record | Result in the record |
|---|---|---|
| `http.send` | the method, and the URL without its user, query and fragment | the status, the body, the code of an error, and the allowed headers |
| `rand.intn` | `n` | the number |
| `uuid.rfc4122` | none | the UUID |
| `net.lookup_ip_addr` | the name | the addresses |
| `io.jwt.encode_sign`, `io.jwt.encode_sign_raw` | not recorded | not recorded |

**Headers.** The application allows request headers and response headers by name, and each name works. The docs warn
about `Authorization`, `Cookie`, `Set-Cookie` and `Proxy-Authorization`, because they normally hold a secret. To record all the headers,
the application sets `dangerouslyRecordAllHeaders`. An application can replace each filter, and a filter that records
everything has a name that starts with `dangerously`.

**The replay.** The evaluation is deterministic, so the calls come in the order of the record. `CallReplay` gives the
next outcome if its builtin and its filtered args are the same. If they differ, if the record has no more calls, or if
calls are left at the end, `reproduce` fails and names the call. It never falls back to a real call.

**What an attacker would try:**

- **Hide a fact from the policy.** The policy must see only what the record holds, so the filter also applies to the
  result that the policy gets. But `allow if not resp.headers["x-revoked"]` allows if the filter removes the header. So
  a removed part isn't absent. If a policy reads it by name, the query stops with `unrecorded_value_error`, and there's no decision.
- **Choose the filter.** A caller selects the values of a decision with `include`. If `include=calls` turned the filter
  on, the caller would choose what the policy sees. So the filter belongs to the signer and applies to each query. `include` only
  selects whether the decision holds the record.
- **Read the server's secrets.** The server sends its own credentials with `http.send`, and the caller would get the
  response. So the option of the server is `dangerouslyAllowCallsInAttestations`.
- **Find a secret in an error.** The message of a network error holds the whole URL. The record keeps the code of an
  error, not its message.
- **Use a recorded token.** `io.jwt.encode_sign` gives a token that works until it expires, so its result is as secret as
  its key. An application that wants it in the record sets `dangerouslyRecordSignedTokens`. The key is never in a
  record, whatever the filter says.
- **Find a secret in free text.** A policy can put a token in the first argument of `rand.intn`. The order of the calls
  identifies a call, so the record doesn't need that argument.
- **Write a false record.** A replay shows that the output follows from the record. Only the signature says that the
  record is what happened. Verify the decision before you reproduce it.

**What the filters can't see.** The path of a URL can be a secret (a webhook of Slack), and so can a response body (an
access token). A server can also send a request header back in its body. An application that calls such an address
replaces the filter for it.

**`opa.runtime`.** A signed decision holds the value of `opa.runtime` if the policy reads it, and an application can put
environment variables in it. It gets the same treatment: the signer has an allowlist of its keys, the policy sees only those, and a
read of another key by name stops the query.

### The debugger

The debugger and the demo show the input as JSON. They evaluate the query again without a tracer, with
`LazyValue.of(Sources.of(input), "input", record)`: a lazy value over the complete input. Then they mark each path of
the record in the JSON view:

- A `value` read marks the value.
- A `keys` or `size` read marks the braces of the object.
- An `absent` read shows the missing key as a ghost line, for example `token: (absent)`.

A source over a complete value fetches nothing, so this costs one more evaluation.

### The cost when nothing is lazy

- `Obj` becomes an `open` class, and its members that read the map become `open`. If the JVM did not load a lazy class,
  the JIT compiler sees one implementation and calls the members with no check of the class.
- `Value` gets `deferred`. A container computes it in the loop that computes its hash. Make it a field of `Value`, so
  the read is not a virtual call.
- A call of a user function checks if an arg is deferred.

The spike measured these costs with `LazyCostTest`: a loop of evaluations of a policy, and a loop that makes objects,
arrays and sets. It ran three pairs of runs, with and without the spike, on a shared machine with a load average of 42
to 55:

| Run | Evaluation, median (µs) | Construction, minimum (ns) |
|---|---|---|
| 1 | 111.5 with, 201.1 without | 1459 with, 1219 without |
| 2 | 147.7 with, 228.9 without | 1458 with, 1337 without |
| 3 | 123.0 with, 120.9 without | 1526 with, 812 without |

The noise of the evaluation is larger than a difference. The construction of values was slower with the spike in each
pair, because the spike has a second loop over the elements for `deferred`. The implementation must compute `deferred`
in the loop of the hash, and step 1 of the plan runs `benchGate` before and after the change.

### OPA compatibility

OPA has no lazy input. Here, compatibility means three things:

- A query over a lazy value gives the same result as over the plain value. The conformance suite runs in a lazy mode
  to prove it, as it runs with a tracer and with a cache now.
- The record has no effect on a result.
- A source error is a rego4k error code, `source_error`. OPA has no such error. An error handling changes the
  document that the policy sees, as a `with` does. It does not change the semantics of Rego.

### Open risks

- **A new `Value` method.** A method of `Obj` that is not `open` and reads the map directly would bypass the record. A
  test must call each public member of `Obj` on a lazy object.
- **Code that reads a value in full by accident**, for example `toString` in a log message during the evaluation. The
  record would be correct, but too large.
- **Concurrency.** A lazy object keeps the nodes that it read in a mutable map. One evaluation uses it at a time. Two
  concurrent queries need two lazy values. The API makes a lazy value for each evaluation.
- **Deep values.** A deferred hash uses recursion. A source must not give a document deeper than the stack allows, or
  the hash must use a loop.
- **The record of `with`.** An override of a key below a lazy object reads the keys of the source only if the policy
  reads the keys. The spike did not test a lazy value inside the value of a `with`.
- **Partial evaluation.** A lazy value is a known value for partial evaluation. The specification does not combine an
  unknown input with a lazy input.

### Questions for the owner

The owner answered all the questions on 2026-12-04. A decision with the values of its reads reproduces itself (see
"Signed decisions").

## Ideas to specify

These ideas are not designed yet. They are not part of the current work. The next step for each is a
**specification**.

### The language server over a WebSocket, for an editor in the browser

**Now.** The language server runs only on the standard input and output, because a desktop editor starts it as a
process.

**The idea.** An editor in the browser, for example [Monaco](https://microsoft.github.io/monaco-editor/) (the editor
of VS Code), cannot start a process. It connects to a language server over a **WebSocket**, and lsp4j has a module for
this.

A **WebSocket route** in the server would give the debugger's editor completion, go-to-definition and diagnostics, with
the same server as VS Code or IntelliJ.

**Questions to answer first:**

- whether the server module or the debugger owns the route;
- how the server limits the number of sessions and their memory;
- how a session sees the files of a bundle;
- whether the editor in the debugger stays a plain text area.
