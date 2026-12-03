// `rego4k`: the command line with the commands of each module in `modules/cli`, and OPA's builtins. `./gradlew :cli-full:cli`
// (or `just cli`) writes the runnable jar `rego4k.jar` and its start script `rego4k` to `build/cli`. See the README.

plugins { id("library") }

dependencies {
    implementation(project(":cli-opa"))
    implementation(project(":cli-decision-signing"))
    implementation(project(":cli-shaking"))
    implementation(project(":cli-server"))
    implementation(project(":builtins-stdlib-pure"))
    implementation(project(":builtins-stdlib-provided"))
    implementation(project(":builtins-stdlib-impure"))
    implementation(project(":builtins-yaml"))
}

// One runnable jar with the classes of the module and of all its dependencies: `java -jar rego4k.jar eval ...`. No
// dependency has a file in `META-INF/services`, so the jar needs no merge of such files, and a duplicate file stops the
// build, except the file LICENSE of the jars of http4k. The signatures of a jar would not be valid for the new jar, so the task leaves them out.
val uberJar = tasks.register<Jar>("uberJar") {
    description = "Builds rego4k.jar: the command line, with all its dependencies"
    archiveFileName.set("rego4k.jar")
    destinationDirectory.set(layout.buildDirectory.dir("uberjar"))
    manifest { attributes("Main-Class" to "rego4k.cli.full.MainKt", "Implementation-Version" to project.version) }
    from(sourceSets.main.map { it.output })
    // The jars of the other modules are outputs of their tasks, so the task depends on them.
    dependsOn(configurations.runtimeClasspath)
    from(configurations.runtimeClasspath.map { classpath -> classpath.map { zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class", "META-INF/versions/*/module-info.class")
    }
    duplicatesStrategy = DuplicatesStrategy.FAIL
    // Each jar of http4k has the same file LICENSE, the Apache License 2.0. The jar keeps one copy.
    filesMatching("LICENSE") { duplicatesStrategy = DuplicatesStrategy.EXCLUDE }
}

tasks.register<Sync>("cli") {
    description = "Writes rego4k.jar and its start script rego4k to build/cli"
    from(uberJar)
    from("rego4k") { filePermissions { unix("rwxr-xr-x") } }
    into(layout.buildDirectory.dir("cli"))
}
