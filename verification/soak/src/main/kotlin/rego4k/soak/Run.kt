package rego4k.soak

import rego4k.fuzz.Tools
import rego4k.fuzz.records.FuzzSection
import rego4k.fuzz.records.Machine
import rego4k.fuzz.records.Report
import rego4k.fuzz.targets
import rego4k.fuzz.targets.Target
import rego4k.soak.batches.Batch
import rego4k.soak.batches.Focus
import rego4k.soak.batches.MINIMUM_BYTES
import rego4k.soak.batches.MutationSection
import rego4k.soak.batches.Score
import rego4k.soak.batches.Targets
import rego4k.soak.batches.batches
import rego4k.soak.batches.directory
import rego4k.soak.batches.mutants
import rego4k.soak.batches.pitCommand
import rego4k.soak.batches.pitThreads
import java.io.File
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant

/**
 * A soak run with the [settings]. [start] runs the phases of the [Schedule] until the time is over, and continues
 * from the [State] of an earlier start. Each round of fuzzing and each batch of PIT is a child process (see [Children]).
 * The run writes the state and the report after each round and each batch. It stops when the file `STOP` exists in the
 * state directory, or on Ctrl-C. Then it stops the child process, and writes the report so far.
 */
class Run(private val settings: Settings) {
    private val state = State(settings.state)
    private val schedule = Schedule(settings.hours)
    private val children = Children()
    private val java = ProcessHandle.current().info().command().get()
    private val workers = (Machine.processors / 2).coerceIn(1, 6)
    private val targets: List<Target<*>> = targets(Tools(settings.opa, settings.opaTests, slow = false)).filter { settings.targets?.containsMatchIn(it.name) ?: true }
    private val mutation by lazy { Targets.read(settings.mutationTargets) }

    private val focus = settings.targets?.let { Focus(it, targets.flatMap { target -> target.code }.distinct()) }
    private val batches: List<Batch> by lazy { batches(mutation.modules, focus).filter { settings.mutate?.containsMatchIn(it.id) ?: true } }
    @Volatile private var stopping = false
    private var failedRounds = 0

    /** The batches that PIT must do. PIT tries a failed batch again after the others, because a test can fail on a loaded machine. */
    private fun pending(): List<Batch> {
        val tries = state.batches.rows().groupBy { it["batch"] }
            .mapValues { (_, rows) -> rows.filter { it["package"] == rows.first()["package"] }.map { it["status"] } }
        fun left(batch: Batch) = tries[batch.id].orEmpty().let { it.size < TRIES && "done" !in it }
        return batches.filter(::left).sortedBy { tries[it.id].orEmpty().size }
    }

    private fun stopRequested() = stopping || state.stopFile.exists()

    /** The plan of the run, for `--dry-run`: the time of each phase, the targets, and the batches of PIT. */
    fun plan(): String = buildString {
        val fuzzed = state.seconds(Phase.FUZZING)
        val mutated = state.seconds(Phase.MUTATION)
        val pending = pending()
        val available = Machine.availableMemory()
        appendLine("The soak run in ${state.directory}: ${settings.hours} h. Fuzzing first: ${hours(schedule.fuzzSeconds)} h. Then PIT.")
        appendLine("Done: fuzzing ${hours(fuzzed)} h, PIT ${hours(mutated)} h. Left: ${hours(schedule.remaining(fuzzed, mutated))} h. " +
            "Next phase: ${schedule.next(fuzzed, mutated, pending.isNotEmpty())?.key ?: "none, the run is complete"}.")
        appendLine("Fuzzing: rounds of ${settings.seconds} s for each of ${targets.size} targets, on $workers threads: ${targets.joinToString(", ") { it.name }}.")
        appendLine("PIT: ${batches.size} batches in ${batches.map { it.target.name }.distinct().size} modules (${batches.sumOf { it.bytes } / 1024} KB of bytecode). " +
            "Done: ${batches.size - pending.size}. With ${Machine.gigabytes(available)} GB free now, PIT gets ${pitThreads(available, Machine.processors)} threads (0: it waits).")
        appendLine("The next batches:")
        pending.take(10).forEach { appendLine("  ${it.id} (${it.bytes / 1024} KB, ${it.classes.size} classes)") }
    }

    fun start() {
        state.stopFile.delete()
        val main = Thread.currentThread()
        Runtime.getRuntime().addShutdownHook(Thread {
            stopping = true
            children.close()
            main.join(30_000)
        })
        val ending = loop()
        report(ending)
        println("The soak run is $ending. The report: ${state.report}")
    }

    /** Runs a round or a batch at a time, until the time is over or the run must stop. Returns the status of the run. */
    private fun loop(): String {
        report("running")
        while (true) {
            if (stopRequested()) return STOPPED
            val fuzzed = state.seconds(Phase.FUZZING)
            val mutated = state.seconds(Phase.MUTATION)
            val phase = schedule.next(fuzzed, mutated, pending().isNotEmpty()) ?: return "complete"
            if (failedRounds >= 3 && phase == Phase.FUZZING) return "failed: 3 rounds of fuzzing failed. See the logs in ${state.directory}/logs"
            val deadline = Instant.now().plusSeconds(schedule.remaining(fuzzed, mutated).toLong() + 1)
            val started = System.nanoTime()
            when (phase) {
                Phase.FUZZING -> fuzz(deadline)
                Phase.MUTATION -> mutate(pending().first(), deadline)
            }
            state.addSeconds(phase, (System.nanoTime() - started) / 1e9)
            report(if (stopRequested()) STOPPED else "running")
        }
    }

    /**
     * Runs one round of fuzzing. The first round finds the keys of the known differences of the gate, and the second
     * examines the targets with a fixed set of cases. Each other round has a new seed.
     */
    private fun fuzz(deadline: Instant) {
        val (fixed, seeded) = targets.partition { !it.seeded }
        when {
            state.records.knownKeys == null -> round("known differences", listOf("--keys"), targets, deadline)
            fixed.isNotEmpty() && !state.fixedTargetsDone ->
                if (round("fixed cases", listOf("--count=${Int.MAX_VALUE}"), fixed, deadline)) state.fixedTargetsDone = true
            seeded.isEmpty() -> return
            else -> {
                val seed = state.pendingSeed ?: newSeed().also { state.pendingSeed = it }
                if (round("seed $seed", listOf("--seed=$seed", "--seconds=${settings.seconds}"), seeded, deadline)) state.pendingSeed = null
            }
        }
    }

    /** Runs the fuzzer with the [flags] in a child JVM. It adds its rounds to the state. Returns true if the round ended, also if it failed. */
    private fun round(name: String, flags: List<String>, selected: List<Target<*>>, deadline: Instant): Boolean {
        if (!memoryFor(ROUND_MEMORY, deadline)) return false
        val command = listOf(java, "-Xmx$ROUND_HEAP", "-XX:+ExitOnOutOfMemoryError", "-Xss512m", "-cp", System.getProperty("java.class.path"), "rego4k.fuzz.FuzzKt",
            settings.opa.absolutePath, settings.opaTests.absolutePath, state.directory.absolutePath, "--continue", "--workers=$workers",
            "--targets=${selected.joinToString("|", "^(", ")$") { Regex.escape(it.name) }}") + flags
        val log = File(state.directory, "logs/${name.replace(' ', '-')}.log")
        val ending = children.run(command, settings.opa.absoluteFile.parentFile, log, deadline, ::stopRequested)
        when (ending) {
            Ending.Stopped -> return false
            Ending.LowMemory -> failed(name, "stopped, because less than 1 GB of memory was free")
            is Ending.Exited -> if (ending.code == 0) failedRounds = 0 else {
                failedRounds++
                failed(name, "failed with the exit code ${ending.code}, see ${log.relativeTo(state.directory)}")
            }
        }
        return true
    }

    private fun failed(name: String, status: String) =
        state.records.rounds.append(listOf(state.records.rounds.rows().size + 1, name, "", status, 0, 0, 0, 0, "", "%.1f".format(Machine.loadAverage()), Machine.gigabytes(Machine.availableMemory())))

    /** Runs PIT on the [batch], when enough memory is free. */
    private fun mutate(batch: Batch, deadline: Instant) {
        if (!memoryFor(MINIMUM_BYTES, deadline)) return
        val available = Machine.availableMemory()
        val threads = pitThreads(available, Machine.processors)
        val dir = File(state.directory, directory(batch.id))
        val load = "%.1f".format(Machine.loadAverage())
        val started = System.nanoTime()
        val command = pitCommand(java, mutation, batch, threads, dir, focus)
        val ending = children.run(command, batch.target.directory, File(dir, "pit.log"), deadline, ::stopRequested)
        if (ending == Ending.Stopped) return
        val done = ending == Ending.Exited(0)
        val mutants = if (done) mutants(dir) else emptyList()
        mutants.filter { it.status == "SURVIVED" }.forEach { state.survivors.append(listOf(batch.id, it.className, it.line, it.mutator, it.description)) }
        val status = if (done) "done" else if (ending is Ending.Exited) "failed (exit code ${ending.code})" else "failed (less than 1 GB of memory was free)"
        val seconds = "%.0f".format((System.nanoTime() - started) / 1e9)
        val byPackage = mutants.groupBy { batch.packageOf(it.className) }
        for (pkg in batch.packages) {
            state.batches.append(listOf(batch.id, pkg, status, threads, seconds) + Score.of(byPackage[pkg].orEmpty()).columns + listOf(load, Machine.gigabytes(available)))
        }
    }

    /** Waits until [bytes] of memory are free. Returns false if the run must stop first. */
    private fun memoryFor(bytes: Long, deadline: Instant): Boolean {
        while (Machine.availableMemory() < bytes) {
            println("The run waits for memory: ${Machine.gigabytes(Machine.availableMemory())} GB free, ${Machine.gigabytes(bytes)} GB necessary.")
            repeat(30) {
                if (stopRequested() || Instant.now() > deadline) return false
                Thread.sleep(2000)
            }
        }
        return true
    }

    private fun report(status: String) {
        val time = Duration.ofSeconds((state.seconds(Phase.FUZZING) + state.seconds(Phase.MUTATION)).toLong())
        val sections = listOf(FuzzSection(state.records, targets.map { it.name }), MutationSection(state.directory, state.batches.rows(), state.survivors.rows(), batches))
        Report(TITLE, status, state.facts(settings.opa), time, sections).write(state.report)
    }

    /** A new seed. It is never 1, the seed of the fuzz gate. */
    private fun newSeed() = SecureRandom().nextLong(2, 1_000_000_000)

    private companion object {
        const val TITLE = "Soak run"
        const val STOPPED = "stopped"

        /** The number of times that PIT tries a batch. */
        const val TRIES = 2
        const val ROUND_HEAP = "2g"

        /** The free memory that a round needs: its heap, and an OPA server and `opa eval` for each thread. */
        const val ROUND_MEMORY = 3 * Machine.GB
    }
}
