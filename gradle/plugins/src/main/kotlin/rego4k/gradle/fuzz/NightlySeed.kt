package rego4k.gradle.fuzz

import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.process.CommandLineArgumentProvider
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The flag `--seed=<seed>` of a nightly run. If [seed] is null, the seed is the date of the run, for example `20261130`.
 * The task makes the flag when it runs, not when Gradle configures it. Thus a configuration from the configuration
 * cache does not give the seed of an earlier day.
 */
class NightlySeed(
    @get:Input
    @get:Optional
    val seed: String?,
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("--seed=${seed ?: LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}")
}
