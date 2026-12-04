Nothing is on **Maven Central** yet. The first release will put each module there in the group `dev.rego4k`, with the BOM
[`rego4k-bom`](/docs/modules/#rego4k-bom), which gives each module the same version.

Until then, run `./gradlew publishToMavenLocal` in a clone of [the repository](https://github.com/rego4k/rego4k), and
add `mavenLocal()` to the repositories of your build.
