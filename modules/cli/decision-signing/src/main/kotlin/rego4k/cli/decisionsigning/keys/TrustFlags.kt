package rego4k.cli.decisionsigning.keys

import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.UsageException
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Trust
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * The flags of a `Trust`, with the [prefix] of their names. The commands use the prefix `trusted` for the signer of a
 * decision, and `upstream` for the systems that sign inputs:
 * - `--<prefix>-key <key id>=<PEM file>`: a trusted key with its key ID, for example `--upstream-key billing=billing.pub`.
 *   The flag can occur more than one time.
 * - `--<prefix>-authority <PEM file>`: the certificates of trusted authorities. The flag can occur more than one time.
 * - `--<prefix>-algorithm <algorithm>`: the algorithm of the keys, or of the keys of the certificates.
 *
 * A trust has keys or authorities. It cannot have both.
 */
class TrustFlags(private val prefix: String) {
    val flags = listOf(
        Flag("$prefix-key", null, FlagType.Text),
        Flag("$prefix-authority", null, FlagType.Text),
        Flag("$prefix-algorithm", null, ALGORITHMS),
    )

    /**
     * The trust of [line], or null if [line] has no keys and no authorities with the prefix. If the flags are not valid
     * together, this function throws a [UsageException].
     */
    fun trust(line: CommandLine): Trust? {
        val keys = line.texts("$prefix-key")
        val authorities = line.texts("$prefix-authority")
        val algorithm = line.text("$prefix-algorithm")
        if (keys.isEmpty() && authorities.isEmpty()) {
            if (algorithm != null) throw UsageException("--$prefix-algorithm needs --$prefix-key or --$prefix-authority")
            return null
        }
        if (keys.isNotEmpty() && authorities.isNotEmpty()) throw UsageException("--$prefix-key and --$prefix-authority cannot occur together")
        if (algorithm == null) throw UsageException("--$prefix-key and --$prefix-authority need --$prefix-algorithm")
        val signatureAlgorithm = SignatureAlgorithm.valueOf(algorithm)
        if (authorities.isNotEmpty()) return Trust.Authorities(authorities.joinToString("\n") { Path.of(it).readText() }, signatureAlgorithm)
        return Trust.Keys(
            keys.associate { flag ->
                if ('=' !in flag) throw UsageException("the value of --$prefix-key is <key id>=<PEM file>: $flag")
                flag.substringBefore('=') to Key(Path.of(flag.substringAfter('=')).readText(), signatureAlgorithm)
            },
        )
    }

    /** The trust of [line]. If [line] has no keys and no authorities with the prefix, this function throws a [UsageException]. */
    fun required(line: CommandLine): Trust = trust(line) ?: throw UsageException("give --$prefix-key or --$prefix-authority")
}
