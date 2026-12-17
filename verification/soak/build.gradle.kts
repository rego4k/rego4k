// The soak run: fuzzing and mutation testing for a number of hours, with a report. See `README.md`.
// `./gradlew soak -Phours=48` starts the run, or continues it from `verification/soak/state/` (`-Pstate=<dir>` gives
// another directory). `-PdryRun` prints the plan and runs nothing. `-Ptargets=<regex>` examines only some targets of the
// fuzzer, and mutates only their code. `-Pseconds=N` and `-Pmutate=<regex>` make a short run.

import info.solidsoft.gradle.pitest.PitestPluginExtension
import info.solidsoft.gradle.pitest.PitestTask
import rego4k.gradle.conformance.FetchOpaTests
import rego4k.gradle.fuzz.FuzzArguments
import rego4k.gradle.soak.MutationTarget
import rego4k.gradle.soak.MutationTargets

plugins { id("library") }

val mutation = project(":mutation")
val impure = project(":builtins-stdlib-impure")
val modulesDir = rootDir.resolve("modules")
val libraries = rootProject.subprojects.filter { it.projectDir.startsWith(modulesDir) }
(libraries + mutation).forEach { evaluationDependsOn(it.path) }
fun Project.sourceSet(name: String) = extensions.getByType<SourceSetContainer>()[name]

// The targets of PIT: each library module with a main source set. For the modules that `./gradlew pitest` mutates (core
// and stdlib-pure), PIT runs as `./gradlew pitest` does: with the tests of the module `mutation` (the conformance suite and
// the fuzz gate) in its directory. Each other module runs its own tests in its own directory, because its tests read
// files by a path from that directory.
val pitest = mutation.extensions.getByType<PitestPluginExtension>()
val pitestTask = mutation.tasks.named<PitestTask>("pitest").get()
val opaTests = impure.tasks.named<FetchOpaTests>("fetchOpaTests").flatMap { it.directory }
val mutationTargets = tasks.register<MutationTargets>("mutationTargets") {
    description = "Writes the targets of PIT for the soak run"
    pit.from(mutation.configurations["pitest"])
    excludedTests.set(pitest.excludedTestClasses)
    file.set(layout.buildDirectory.file("soak/mutation-targets.properties"))
    targets.set(libraries.filter { it.extensions.findByType<SourceSetContainer>()?.findByName("main") != null }.map { library ->
        val main = library.sourceSet("main")
        val gated = main.output.classesDirs.files.any { it in pitest.additionalMutableCodePaths.get() }
        MutationTarget(
            name = library.name,
            directory = (if (gated) pitestTask.workingDir else library.projectDir).absolutePath,
            classes = main.output.classesDirs,
            sources = main.allSource.sourceDirectories.filter { it.isDirectory },
            classpath = if (gated) mutation.sourceSet("test").runtimeClasspath else library.sourceSet("test").runtimeClasspath,
            jvmArgs = if (gated) pitest.jvmArgs.get() else listOf("-Xmx2g", "-Dopa.tests.dir=${opaTests.get().asFile}"),
        )
    })
}

val opa = layout.projectDirectory.file(providers.environmentVariable("OPA_BIN").orElse(rootDir.resolve(".bench-tools/opa").path))
tasks.register<JavaExec>("soak") {
    group = "verification"
    description = "Runs fuzzing and mutation testing for -Phours=N hours, and continues a stopped run. See verification/soak/README.md"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.soak.SoakKt")
    maxHeapSize = "512m"
    jvmArgs("-Dfuzz.signing.certificates=${project(":fuzz").file("src/main/kotlin/rego4k/fuzz/signing/certificates").absolutePath}")
    dependsOn(mutationTargets)
    // `project`, because in this block `findProperty` and `hasProperty` give the properties of the task.
    val flags = listOf("hours", "targets", "seconds", "mutate").mapNotNull { p -> project.findProperty(p)?.let { "--$p=$it" } } +
        listOfNotNull("--dry-run".takeIf { project.hasProperty("dryRun") }) +
        "--mutation-targets=${mutationTargets.get().file.get().asFile.absolutePath}"
    argumentProviders.add(FuzzArguments(opa, opaTests,
        layout.projectDirectory.dir(providers.gradleProperty("state").orElse("state")), flags))
}

// Adds the report of a run to verification/reports: `./gradlew recordReport -Prun=<directory> -Ptitle="Nightly run"`.
// With `-PonlyNews`, only if the targets with findings are not the same as in the last report with the title.
tasks.register<JavaExec>("recordReport") {
    group = "verification"
    description = "Adds the report of the run in -Prun=<directory> to verification/reports. See verification/reports/README.md"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("rego4k.soak.RecordKt")
    val run = providers.gradleProperty("run")
    val repository = rootDir
    workingDir = repository
    val history = repository.resolve("verification/reports").absolutePath
    val flags = listOfNotNull(project.findProperty("title")?.let { "--title=$it" }, "--only-news".takeIf { project.hasProperty("onlyNews") })
    argumentProviders.add(CommandLineArgumentProvider { listOf(run.get(), history) + flags })
}

dependencies {
    implementation(project(":fuzz"))
}
