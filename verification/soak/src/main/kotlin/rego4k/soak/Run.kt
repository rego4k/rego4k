package rego4k.soak

import rego4k.soak.batches.Batch
import rego4k.soak.batches.Score
import rego4k.soak.batches.Targets
import rego4k.soak.batches.batches
import rego4k.soak.batches.directory
import rego4k.soak.batches.mutants
import rego4k.soak.batches.pitCommand
import rego4k.soak.batches.pitThreads
import rego4k.soak.rounds.Finding
import rego4k.soak.rounds.ROUND
import rego4k.soak.rounds.Sample
import rego4k.soak.rounds.findings
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.util.Properties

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
    private val targets by lazy { Targets.read(settings.targets) }
    private val batches: List<Batch> by lazy { batches(targets.modules).filter { settings.mutate?.containsMatchIn(it.id) ?: true } }
    private val java = ProcessHandle.current().info().command().get()
    private val workers = (Resources.processors / 2).coerceIn(1, 8)
    @Volatile private var stopping = false
    private var known: Set<String>? = null
    private var failedRounds = 0

    private fun pending(): List<Batch> {
        val ended = state.batches.rows().map { it[0] }.toSet()
        return batches.filter { it.id !in ended }
    }

    private fun stopRequested() = stopping || state.stopFile.exists()

    /** The plan of the run, for `--dry-run`: the time of each phase, and the batches of PIT. */
    fun plan(): String = buildString {
        val fuzzed = state.seconds(Phase.FUZZING)
        val mutated = state.seconds(Phase.MUTATION)
        val pending = pending()
        val available = Resources.availableMemory()
        appendLine("The soak run in ${state.directory}: ${settings.hours} h. Fuzzing first: ${hours(schedule.fuzzSeconds)} h. Then PIT.")
        appendLine("Done: fuzzing ${hours(fuzzed)} h, PIT ${hours(mutated)} h. Left: ${hours(schedule.remaining(fuzzed, mutated))} h. " +
            "Next phase: ${schedule.next(fuzzed, mutated, pending.isNotEmpty())?.key ?: "none, the run is complete"}.")
        appendLine("Fuzzing: rounds of ${settings.programs} generated programs and ${settings.programs / 5} programs of the rule index, on $workers threads. " +
            "Rounds so far: ${state.rounds.rows().size}.")
        appendLine("PIT: ${batches.size} batches in ${batches.map { it.target.name }.distinct().size} modules (${batches.sumOf { it.bytes } / 1024} KB of bytecode). " +
            "Done: ${batches.size - pending.size}. With ${Resources.gigabytes(available)} GB free now, PIT gets ${pitThreads(available, Resources.processors)} threads (0: it waits).")
        appendLine("The next batches:")
        pending.take(10).forEach { appendLine("  ${it.id} (${it.bytes / 1024} KB, ${it.classes.size} classes)") }
    }

    fun start() {
        state.hours = settings.hours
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

    /** Runs one round of fuzzing. Before the first round of each start, it finds the keys of the known differences. */
    private fun fuzz(deadline: Instant) {
        val known = known ?: run {
            val dir = File(state.directory, "known")
            val code = child("known", 0, dir, deadline) ?: return
            if (code != 0) return run { failedRounds++ }
            Sample.read(dir).map { it.key }.toSet().also { keys -> state.known.write(keys.sorted().map { listOf(it) }); known = keys }
        }
        val round = state.rounds.rows().size + 1
        val mode = if (state.rounds.rows().none { it[1] == "suite" && it[3] == "done" }) "suite" else "generate"
        val seed = if (mode == "suite") 0 else state.pendingSeed ?: newSeed().also { state.pendingSeed = it }
        val dir = File(state.directory, "rounds/$round")
        val load = Resources.loadAverage()
        val free = Resources.gigabytes(Resources.availableMemory())
        val started = System.nanoTime()
        val code = child(mode, seed, dir, deadline) ?: return
        state.pendingSeed = null
        fun row(status: String, counts: List<Any>) =
            state.rounds.append(listOf(round, mode, seed, status, "%.0f".format((System.nanoTime() - started) / 1e9)) + counts + listOf("%.1f".format(load), free))
        if (code != 0) {
            failedRounds++
            return row("failed (exit code $code)", listOf(0, 0, 0, 0))
        }
        failedRounds = 0
        val samples = Sample.read(dir)
        val before = state.findings.rows().map(Finding::of)
        val after = findings(before, samples, known, round, seed.toString())
        for (f in after.drop(before.size)) File(dir, samples.first { it.key == f.key }.file).copyTo(File(state.directory, f.file), overwrite = true)
        state.findings.write(after.map { it.columns })
        val counts = Properties().apply { File(dir, ROUND).reader().use { load(it) } }
        row("done", listOf(counts.getProperty("cases"), counts.getProperty("differences"), samples.size, after.size - before.size))
    }

    /** Runs a round in a child JVM. Returns its exit code, or null if the run stopped it. */
    private fun child(mode: String, seed: Long, dir: File, deadline: Instant): Int? {
        val command = listOf(java, "-Xmx$ROUND_HEAP", "-Xss512m", "-cp", System.getProperty("java.class.path"), "rego4k.soak.rounds.RoundKt",
            settings.opa.absolutePath, settings.opaTests.absolutePath, dir.absolutePath,
            "--mode=$mode", "--seed=$seed", "--programs=${settings.programs}", "--workers=$workers", "--gate=${settings.gate.absolutePath}")
        val ending = children.run(command, state.directory, File(state.directory, "logs/${dir.name}-$mode.log"), deadline, ::stopRequested)
        return (ending as? Ending.Exited)?.code
    }

    /** Runs PIT on the [batch], when enough memory is free. */
    private fun mutate(batch: Batch, deadline: Instant) {
        val threads = threads(deadline) ?: return
        val dir = File(state.directory, directory(batch.id))
        val load = Resources.loadAverage()
        val free = Resources.gigabytes(Resources.availableMemory())
        val started = System.nanoTime()
        val ending = children.run(pitCommand(java, targets, batch, threads, dir), batch.target.directory, File(dir, "pit.log"), deadline, ::stopRequested)
        if (ending !is Ending.Exited) return
        val mutants = if (ending.code == 0) mutants(dir) else emptyList()
        mutants.filter { it.status == "SURVIVED" }.forEach { state.survivors.append(listOf(batch.id, it.className, it.line, it.mutator, it.description)) }
        val status = if (ending.code == 0) "done" else "failed (exit code ${ending.code})"
        val seconds = "%.0f".format((System.nanoTime() - started) / 1e9)
        val byPackage = mutants.groupBy { batch.packageOf(it.className) }
        for (pkg in batch.packages) {
            state.batches.append(listOf(batch.id, pkg, status, threads, seconds) + Score.of(byPackage[pkg].orEmpty()).columns + listOf("%.1f".format(load), free))
        }
    }

    /** The threads of PIT for the free memory. If too little memory is free, it waits. Returns null if the run must stop first. */
    private fun threads(deadline: Instant): Int? {
        while (true) {
            val available = Resources.availableMemory()
            pitThreads(available, Resources.processors).takeIf { it > 0 }?.let { return it }
            println("PIT waits for memory: ${Resources.gigabytes(available)} GB free.")
            repeat(30) {
                if (stopRequested() || Instant.now() > deadline) return null
                Thread.sleep(2000)
            }
        }
    }

    private fun report(status: String) = Report(state, schedule, batches).write(status)

    /** A new seed. It is never 1, the seed of the fuzz gate. */
    private fun newSeed() = SecureRandom().nextLong(2, 1_000_000_000)

    private companion object {
        const val STOPPED = "stopped"
        const val ROUND_HEAP = "3g"
    }
}
