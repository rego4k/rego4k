# rego4k-cli-full

`rego4k-cli-full` is the command `rego4k`: the commands of each module in `modules/cli`, with OPA's builtins
(`Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`). Today these are the commands of
[`rego4k-cli-opa`](../opa/README.md), [`rego4k-cli-decision-signing`](../decision-signing/README.md),
[`rego4k-cli-shaking`](../shaking/README.md) and [`rego4k-cli-server`](../server/README.md). The engine has a
`RegoCache`, so that the server compiles a bundle that did not change only one time.

## Run it

```sh
just cli                                   # writes rego4k.jar and the start script rego4k, and prints the path of the script
rego4k eval -d policies -i input.json data.authz.allow
java -jar rego4k.jar fmt -l policies
rego4k run --server -b bundle.tar.gz --with-debugger
rego4k shake -e authz/allow -o shaken.tar.gz bundle.tar.gz
```

`just cli` runs `./gradlew :cli-full:cli`, which writes the two files to `modules/cli/full/build/cli`. Copy them to a
directory in your `PATH`, or make a link to the script. The script runs `java -jar rego4k.jar` in its own directory,
with the `java` of `JAVA_HOME` or of the `PATH`. `JAVA_OPTS` gives options to the JVM. rego4k needs Java 21 or later.

## The jar

The task `uberJar` is a `Jar` task with no plugin: it copies the classes of the module and of each jar of its runtime
classpath into `rego4k.jar`, with `Main-Class` in the manifest. No dependency has a file in `META-INF/services`, so the
jar needs no merge of such files. A duplicate file stops the build, except the file `LICENSE` of the jars of http4k:
each jar has the same Apache License 2.0, and the jar keeps one copy. The task leaves out the signatures of the jars,
because they would not be valid for the new jar.

## Contents

- `main`: `Cli` with the commands of each module and OPA's builtins.
- `rego4k`: the start script.

## Dependencies

- [`rego4k-cli-opa`](../opa/README.md): the commands of `opa`.
- [`rego4k-cli-decision-signing`](../decision-signing/README.md): the commands of signed decisions.
- [`rego4k-cli-shaking`](../shaking/README.md): the command of tree shaking.
- [`rego4k-cli-server`](../server/README.md): the command of the decision server.
- `rego4k-builtins-stdlib-pure`, `rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure` and
  `rego4k-builtins-yaml`: OPA's builtins. A command line cannot know the builtins that a policy needs, so it has all
  of them.
