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
[AGENTS.md](AGENTS.md).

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
`./gradlew check fuzzGate`. Then it builds, signs and uploads the modules with the new version. If the upload succeeds,
it pushes the tag of the version.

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

In the last two rows with 1000 users, the policy did not fetch the 1000 `bio` fields of 100 characters.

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
- `json.marshal`, `walk` and `json.match_schema` read the whole value, because they need it.
- A builtin that copies an object, for example `object.remove`, reads each value that it copies.

The evidence:

- The 14 builtins of the table gave the precision that the owner listed, with no change to a builtin.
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
- **Read.** One entry of the record: the root (`input` or `data`), the path, the aspect, and a hash.
- **Aspect.** The part of a node that the evaluation read: `absent`, `type`, `size`, `keys` or `value`.
- **Record of the reads.** All the reads of one evaluation. A **recorder** collects them.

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

/** A read: the root (`input` or `data`), the path, the aspect, and the SHA-256 of what the read gave. */
data class Read(val root: String, val path: List<Value>, val aspect: Aspect, val sha256: String?)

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
- **An error** of a source stops the query with an error. It is never undefined, even without strict errors. If a read
  error made a ref undefined, `not input.blocked` would allow a request when the source fails.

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

The record **closes after the output**. If the output holds a lazy value, `evalRecorded` reads the output in full
before it closes the record. The spike found this: in 8 cases of the suite the output was a part of the input, for
example `x := input`.

### The builders

The builders are sugar over `Source`. They have two forms. Both forms can be in one document.

**Kotlin objects, as a Kondor converter.** A property of the builder names a key of the object. The builder calls the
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

**JSON, with the serializers of the application** (the owner's request). An application often has a JSON serializer
for its data classes already: http4k `AutoMarshalling` (Jackson, Gson, Moshi), or Kondor. The JSON form uses it, so
the application does not write a builder for each class:

```text
val json = JsonSources(Jackson)              // in rego4k-http4k-json; any http4k Json<NODE>
val input = Sources.obj {
    "method" to request.method.name
    "user" lazy json { users.load(id) }      // the serializer runs only if the policy reads input.user
}
val whole = json.of(order)                   // a lazy value over the JSON tree of one object
```

- The fetch is lazy for each key of the builder. The serializer runs only when the policy reads the key.
- The serializer writes a whole JSON tree for the object of a key. The conversion of that tree to values is lazy. A
  JSON object is a `Node.Object`, and its children become values only when the policy reads them. Thus the record has
  the precision of the JSON tree, but the getters of the object all run.
- A serializer that writes one property at a time, for example a Kondor converter, can be lazy for each property. A
  later step can add an adapter for Kondor, if Kondor gives its property converters. Jackson can do the same with its
  bean serializers, but `AutoMarshalling` does not give them.

The JSON form does not change the base layer: a JSON tree is one more implementation of `Source`.

### The record format

A read is the root, the path, the aspect and a hash:

```json
{"reads": [
  {"root": "input", "path": ["user", "name"], "aspect": "value", "sha256": "2bd8..."},
  {"root": "input", "path": ["user"], "aspect": "keys", "sha256": "91aa..."},
  {"root": "input", "path": ["users"], "aspect": "size", "sha256": "e3c4..."},
  {"root": "input", "path": ["token"], "aspect": "absent"},
  {"root": "data", "path": ["roles", "alice"], "aspect": "value", "sha256": "f1e0..."}
]}
```

- The hash is the SHA-256 of the canonical JSON (`CanonicalJson`) of what the read gave: the value for `value`, the
  sorted keys as an array for `keys`, the number for `size`, and the type name (`"object"`) for `type`. An `absent`
  read has no hash.
- `CanonicalJson` is in `rego4k-signing-utils` now. The record needs it in core, so it moves to `rego4k.encodings`.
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
- **Data.** A lazy data document is a lazy value at the root `data`. The evaluator merges the base data with the
  documents of the rules at a path where both exist, and the merge reads the keys of the base data there. Thus a lazy
  document is most precise below a path that has no rules, as the roots of a bundle are.
- **The output.** The output can hold a lazy value. The record closes after the output (see "The query API").
- **A tracer.** The tracer formats values in its events. Thus a traced evaluation reads more than an evaluation without
  a tracer. The record of the debugger comes from an evaluation without a tracer.

### The dirty check

A decision keeps its record. The dirty check has two phases, as alien-signals has:

1. **Push.** The source says which paths changed. A decision is perhaps dirty if a path of a read starts with a changed
   path, or if a changed path starts with the path of a read. A change below a `keys` or `size` read counts only if it
   adds or removes a key.
2. **Pull.** For a decision that is perhaps dirty, the check reads each path of the record again, and compares the
   hashes. If all the hashes are the same, the decision is clean. If not, the application evaluates it again.

```text
interface DirtyCheck {
    /** True if [record] has a read that [changed] can affect. It reads nothing. */
    fun affected(record: ReadRecord, changed: List<Pair<String, List<Value>>>): Boolean
    /** True if a read of [record] gives another hash from [sources] now. */
    fun dirty(record: ReadRecord, sources: Map<String, Source>): Boolean
}
```

The pull phase finds a value that changed and then changed back. Then the decision stays clean, as in alien-signals.

The record does not cover all the facts of a decision. A decision is always dirty in these conditions:

- The policy or a plain (not lazy) data document changed.
- The query read a provided value, for example the time of `time.now_ns`, unless the application gives the same value
  again.
- The query called an impure builtin (`calledImpureBuiltin`).

### Signed decisions

A signed decision (see "A signed decision" in `modules/signing/verifier/README.md`) has the subject `input` with the SHA-256 of the
canonical JSON of the whole input. A lazy input has no whole value. To compute the hash would read the whole input, and
then the first goal fails.

The proposal:

- With a lazy input, the predicate gets the field `reads`: the compact record, in the format above.
- The digest of the subject `input` is the SHA-256 of the canonical JSON of the input reads.
- The digest of `data` is the SHA-256 of the canonical JSON of the data reads, if the data is lazy.
- The predicate type changes to `https://rego4k.dev/decision/v2`, because the meaning of the digest changes. A
  verifier of `v1` rejects a `v2` decision. It does not accept a digest with the wrong meaning.

**Reproduce a decision.** A decision with reads can be reproduced from a **partial input**: the parts of the input that
the record names. The spike showed that each case of the suite gives the same outcome with such an input. The verifier
checks each hash of the record against the partial input, and then evaluates the policy. For an unread value whose key
the policy read, the partial input needs a key with a placeholder value.

**Hashes are not secret.** The hash of a value with few possible values, for example `true` or a role, does not hide
the value. A reader can compute the hashes of all the candidates. An application that must hide the values must not
publish the record, or must use a salt.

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
in the loop of the hash, and step 2 of the plan runs `benchGate` before and after the change.

### OPA compatibility

OPA has no lazy input. Here, compatibility means three things:

- A query over a lazy value gives the same result as over the plain value. The conformance suite runs in a lazy mode
  to prove it, as it runs with a tracer and with a cache now.
- The record has no effect on a result.
- A source error is a rego4k error code, `source_error`. OPA has no such error.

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

- **Signed decisions.** Is a new predicate type `decision/v2` correct for a decision with reads? The alternative is an
  optional field `reads` in `v1`, with a subject digest that has a different meaning.
- **Hashes of values with few possible values.** Must the record use a salt, or is a record that does not hide the
  values acceptable?
- **The partial input.** Must `reproduce-decision` accept a partial input, with a placeholder for each unread value whose
  key the policy read?
- **A read error.** Is `source_error` always an error, also without strict errors? The specification says yes.
- **Lazy data.** Is a lazy document at the root `data` sufficient, or must a bundle mount a source at a path?
- **The Kondor adapter.** Must the JSON form be lazy for each property of a Kondor converter? This needs a public API in
  Kondor for its property converters.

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
