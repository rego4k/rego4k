package rego4k.server.signing.inputs

import org.http4k.core.Status.Companion.BAD_REQUEST
import rego4k.encodings.JsonWriter
import rego4k.server.api.errors.ApiError
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.values.Value
import java.time.Duration
import java.time.Instant

/**
 * How the signed decisions accept the signed input of a request. The application gives it to `SignedDecisions.module`.
 * - [upstreams]: the keys or the authorities of the upstream systems that the server trusts.
 * - [required]: if true, the server refuses a request with no signed input. If false, the server signs a decision with
 *   no signed input for such a request.
 * - [window]: the server accepts a signed input only if its timestamp is at most [window] before or after the time of
 *   the server. A larger window allows more difference between the clocks, and keeps more ids in [seenIds].
 * - [seenIds]: the ids of the signed inputs that the server accepted. The server refuses an id that it has.
 */
class SignedInputs @JvmOverloads constructor(
    private val upstreams: Trust,
    private val required: Boolean = true,
    private val window: Duration = Duration.ofMinutes(5),
    private val seenIds: SeenIds = SeenIds(),
) {
    /**
     * The signed input of a request, after these checks, in this order:
     * 1. If [envelope] is null, the request has no signed input. If one is [required], the server refuses the request.
     *    If not, this function gives null.
     * 2. A signature of the envelope verifies with the [upstreams], at the timestamp of the signed input.
     * 3. The signed input is for the SHA-256 of [input], and for the [entrypoint] of the request.
     * 4. Its timestamp is at most [window] before or after [now], the time of the server.
     * 5. The server did not accept its id before. Then the server adds the id to the [seenIds].
     *
     * If a check fails, this function throws an [ApiError] with the status 400 and the reason.
     */
    fun verify(envelope: Value?, input: Value, entrypoint: Query.Entrypoint, now: Instant): SignedInput? {
        if (envelope == null) {
            if (required) throw refused("the request has no signedInput, and the server requires one")
            return null
        }
        val signed = try {
            SignedInput.verify(JsonWriter.write(envelope).toString(), upstreams).also { it.checkFor(Sha256.of(input), entrypoint) }
        } catch (e: DecisionException) {
            throw refused(e.message)
        }
        val timestamp = signed.claim.timestamp
        if (timestamp < now - window) throw refused("it expired: the upstream signed it at $timestamp, and the server accepts it until ${timestamp + window}")
        if (timestamp > now + window) throw refused("the upstream signed it at $timestamp, after the time of the server, $now")
        if (!seenIds.add(signed.claim.id, timestamp + window, now)) throw refused("the server accepted a signed input with the id ${signed.claim.id} before")
        return signed
    }

    private fun refused(reason: String) = ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "the signed input is not valid: $reason")
}
