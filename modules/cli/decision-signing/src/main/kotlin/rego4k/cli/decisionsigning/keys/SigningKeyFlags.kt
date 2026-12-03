package rego4k.cli.decisionsigning.keys

import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.UsageException
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.Key
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * The flags of a signing key, which the commands that sign and the server share:
 * - `--signing-key <PEM file>`: the private key, or the secret of an `HS*` algorithm.
 * - `--signing-algorithm <algorithm>`: the algorithm of the key, for example `ES256`.
 * - `--signing-chain <PEM file>`: the certificate chain of the key, from the certificate of the key to an authority.
 *   It is optional. Each signature holds it, so that a verifier needs only the certificate of the authority.
 * - `--signing-key-id <key id>`: the key ID in each signature. The default is `rego4k`.
 */
object SigningKeyFlags {
    val flags = listOf(
        Flag("signing-key", null, FlagType.Text),
        Flag("signing-algorithm", null, ALGORITHMS),
        Flag("signing-chain", null, FlagType.Text),
        Flag("signing-key-id", null, FlagType.Text),
    )

    /**
     * The signing key of [line], or null if [line] has no `--signing-key`. If [line] has the other flags without
     * `--signing-key`, or `--signing-key` without `--signing-algorithm`, this function throws a [UsageException].
     */
    fun signingKey(line: CommandLine): SigningKey? {
        val key = line.text("signing-key")
        if (key == null) {
            if (flags.any { line.text(it.name) != null }) throw UsageException("--signing-algorithm, --signing-chain and --signing-key-id need --signing-key")
            return null
        }
        val algorithm = line.text("signing-algorithm") ?: throw UsageException("--signing-key needs --signing-algorithm")
        val chain = line.text("signing-chain")?.let { Path.of(it).readText() }
        return SigningKey(line.text("signing-key-id") ?: "rego4k", Key(Path.of(key).readText(), SignatureAlgorithm.valueOf(algorithm)), chain)
    }

    /** The signing key of [line]. If [line] has no `--signing-key`, this function throws a [UsageException]. */
    fun required(line: CommandLine): SigningKey = signingKey(line) ?: throw UsageException("give --signing-key and --signing-algorithm")
}

/** The names of the signature algorithms, as the values of a flag. */
internal val ALGORITHMS = FlagType.Choice(SignatureAlgorithm.entries.map { it.name })
