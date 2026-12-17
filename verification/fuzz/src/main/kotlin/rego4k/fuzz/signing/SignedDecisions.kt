package rego4k.fuzz.signing

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.PropertyBreak
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.Signing
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.Decision
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.io.File
import java.time.Instant
import java.time.InstantSource
import kotlin.random.Random

/**
 * A signed decision never verifies after a tamper, and an untampered one always verifies. The target signs a decision
 * (see `DecisionSigner`), and then mutates the DSSE envelope: it flips a byte of the payload, the signature, a digest
 * or the certificate chain, it swaps fields, or it drops the signatures. The property is: `DecisionVerifier.verify`
 * either rejects the mutated envelope with a [DecisionException], or gives the same decision as the untampered one. It
 * must never give a different decision (a forgery), and it must never throw another kind of exception (a crash).
 *
 * The target verifies with the keys of the signer (`Trust.Keys`) for each of the 13 algorithms, and with a trusted
 * authority (`Trust.Authorities`) and the certificate chain of the key for some cases (the fixed ES256 certificates in
 * `certificates/`, which are valid from 2026 to 2036, so the timestamp of the decision is in 2026).
 */
class SignedDecisions : Target<SigningCase> {
    override val name = "signing/tampering"
    override val code = listOf("rego4k.signing.verifier", "rego4k.signing.algorithms", "rego4k.signing.jws", "rego4k.signing.encodings", "rego4k.signing.keys")
    override val gateCount = 60

    override fun cases(seed: Long, index: Int): List<SigningCase> {
        val rng = Random(seed * 1_000_003 + index)
        val base = authentic(rng, "sig$seed-$index")
        val mutations = Mutations.of(base, rng)
        return listOf(base.case("authentic", base.envelope, authentic = true)) +
            mutations.map { (label, envelope) -> base.case(label, envelope, authentic = false) }
    }

    override fun examiner() = Examiner<SigningCase> { case ->
        val result = try {
            DecisionVerifier(case.trust).verify(case.envelope)
        } catch (_: DecisionException) {
            null
        } catch (e: Throwable) {
            return@Examiner crash(case, e)
        }
        when {
            case.authentic && result != case.original ->
                break_(case, "REJECTED_VALID", "the verifier did not give the authentic decision: $result")
            !case.authentic && result != null && result != case.original ->
                break_(case, "FORGERY", "the verifier accepted a tampered envelope as a different decision: $result")
            else -> Verdict.Holds
        }
    }

    /** An authentic signed decision at the [index] of a seed, with the trust that verifies it. */
    private fun authentic(rng: Random, index: String): Authentic {
        val entrypoint = ENTRYPOINTS.random(rng)
        val input = Obj.of("user" to Str(USERS.random(rng)))
        val principal = if (rng.nextBoolean()) Principal("https://login.example.com", SUBJECTS.random(rng)) else null
        // A quarter of the cases verify a certificate chain with a trusted authority. The rest verify with the key.
        return if (rng.nextInt(4) == 0) {
            val key = SigningKey("decisions", Key(certificate("leaf.key"), SignatureAlgorithm.ES256), certificate("leaf.pem") + certificate("intermediate.pem"))
            sign(index, key, Trust.Authorities(certificate("root.pem"), SignatureAlgorithm.ES256), entrypoint, input, principal)
        } else {
            val algorithm = SignatureAlgorithm.entries.random(rng)
            val keys = SigningKeys.of(algorithm)
            sign(index, SigningKey("decisions", keys.first, null), Trust.Keys(mapOf("decisions" to keys.second)), entrypoint, input, principal)
        }
    }

    private fun sign(index: String, key: SigningKey, trust: Trust, entrypoint: String, input: Obj, principal: Principal?): Authentic {
        val signed = Signing(REGO, key).decision(BUNDLE).sign(Query.Entrypoint(entrypoint), input, DATA, principal)
        return Authentic(index, trust, signed.decision, signed.envelope, entrypoint, principal)
    }

    private fun break_(case: SigningCase, kind: String, outcome: String) = PropertyBreak(kind, kind, outcome, "$outcome\n\n${case.text}")

    private fun crash(case: SigningCase, e: Throwable) =
        PropertyBreak("CRASH", "CRASH | ${e.javaClass.simpleName}", "the verifier threw $e", "the verifier threw $e, not a DecisionException\n\n${case.text}")

    private fun certificate(file: String) = certificates.resolve(file).readText()

    /** A caller gives the path if it runs the fuzzer from another module. */
    private val certificates = File(System.getProperty("fuzz.signing.certificates", "src/main/kotlin/rego4k/fuzz/signing/certificates"))

    private companion object {
        /** The clock of the signer. The ES256 certificates of `certificates/` are valid from 2026 to 2036. */
        val TIMESTAMP: Instant = Instant.parse("2026-12-01T10:00:00Z")
        val REGO = Rego(Builtins.stdlib(Re2Engine), clock = InstantSource.fixed(TIMESTAMP))
        val BUNDLE = Bundle.of(
            listOf(
                "authz/policy.rego" to """
                    package authz

                    default allow := false
                    allow if input.user in data.admins
                    level := count(data.admins)
                """.trimIndent().toByteArray(),
                "data.json" to """{"admins": ["alice"]}""".toByteArray(),
            ),
        )
        val DATA: Obj = BUNDLE.data(REGO)
        val ENTRYPOINTS = listOf("authz/allow", "authz/level", "authz/missing")
        val USERS = listOf("alice", "bob")
        val SUBJECTS = listOf("billing", "payroll")
    }
}

/** The authentic signed decision of an index, before any tamper. */
class Authentic(
    val index: String,
    val trust: Trust,
    val original: Decision,
    val envelope: String,
    val entrypoint: String,
    val principal: Principal?,
) {
    /** The case of the [envelope] with the [label]. [authentic] is true only for the untampered envelope. */
    fun case(label: String, envelope: String, authentic: Boolean) =
        SigningCase("$index/$label", trust, original, envelope, authentic, text(label, authentic))

    private fun text(label: String, authentic: Boolean): String {
        val payload = JsonWriter.write(JsonReader.parse(String(Envelope.parse(envelope).payload))).toString()
        val trustText = if (trust is Trust.Authorities) "authorities ES256" else "keys"
        val note = if (authentic) "it must verify and give this decision" else "a tamper must be rejected or give the untampered decision"
        return "name: $index/$label\nmutation: $label\ntrust: $trustText\nentrypoint: $entrypoint\nprincipal: ${principal?.subject}\n# $note\npayload: $payload\n"
    }
}

/** A case of the signing target: the [envelope] that the verifier reads, the [trust], and the [original] authentic decision. */
class SigningCase(
    override val name: String,
    val trust: Trust,
    val original: Decision,
    val envelope: String,
    val authentic: Boolean,
    override val text: String,
) : Case {
    override val size get() = envelope.length
}

/** The mutations of an authentic envelope. Each one must leave the verifier unable to give a different decision. */
object Mutations {
    /** The mutated envelopes of [authentic], by a label, with the byte positions chosen by [rng]. */
    fun of(authentic: Authentic, rng: Random): List<Pair<String, String>> {
        val envelope = Envelope.parse(authentic.envelope)
        val raw = authentic.envelope
        val payload = JsonReader.parse(String(envelope.payload)) as Obj
        val predicate = payload["predicate"] as Obj
        return buildList {
            add("payload-byte" to reserialize(envelope, flip(envelope.payload, rng)))
            add("sig-byte" to reserialize(envelope) { it.copy(sig = flip(it.sig, rng)) })
            add("payload-type" to Envelope(envelope.payloadType + "x", envelope.payload, envelope.signatures).json())
            add("keyid" to reserialize(envelope) { it.copy(keyId = it.keyId + "-other") })
            add("drop-signatures" to Envelope(envelope.payloadType, envelope.payload, emptyList()).json())
            add("output" to reserialize(envelope, payload.with(Str("predicate"), predicate.with(Str("output"), Str("forged")))))
            add("digest" to reserialize(envelope, flipDigest(payload, predicate, rng)))
            add("swap-fields" to reserialize(envelope, swapPolicyData(payload, predicate)))
            add("json-byte" to flipText(raw, rng))
            add("truncate" to raw.substring(0, raw.length / 2))
            if (envelope.signatures.firstOrNull()?.certificates?.isNotEmpty() == true) {
                add("x5c-byte" to reserialize(envelope) { s -> s.copy(certificates = s.certificates.mapIndexed { i, c -> if (i == 0) flip(c, rng) else c }) })
                add("x5c-drop-leaf" to reserialize(envelope) { s -> s.copy(certificates = s.certificates.drop(1)) })
            }
        }
    }

    private fun Envelope.Signature.copy(keyId: String = this.keyId, sig: ByteArray = this.sig, certificates: List<ByteArray> = this.certificates) =
        Envelope.Signature(keyId, sig, certificates)

    /** The envelope with each signature changed by [change]. */
    private fun reserialize(envelope: Envelope, change: (Envelope.Signature) -> Envelope.Signature) =
        Envelope(envelope.payloadType, envelope.payload, envelope.signatures.map(change)).json()

    /** The envelope with the [payload] as its new payload. */
    private fun reserialize(envelope: Envelope, payload: ByteArray) = Envelope(envelope.payloadType, payload, envelope.signatures).json()

    private fun reserialize(envelope: Envelope, payload: Value) = reserialize(envelope, JsonWriter.write(payload).toString().toByteArray())

    /** The bytes with one byte at a random position changed to another value. */
    private fun flip(bytes: ByteArray, rng: Random): ByteArray {
        if (bytes.isEmpty()) return byteArrayOf(1)
        val i = rng.nextInt(bytes.size)
        return bytes.copyOf().also { it[i] = (it[i].toInt() xor (1 + rng.nextInt(255))).toByte() }
    }

    /** The text with one character at a random position changed to another character. */
    private fun flipText(text: String, rng: Random): String {
        if (text.isEmpty()) return "x"
        val i = rng.nextInt(text.length)
        return text.substring(0, i) + (text[i].code xor (1 + rng.nextInt(90))).toChar() + text.substring(i + 1)
    }

    /** The payload with one hex digit of the digest of the policy, the input or the data changed. */
    private fun flipDigest(payload: Obj, predicate: Obj, rng: Random): Value {
        val policy = predicate["policy"] as Obj
        val sha = (policy["sha256"] as Str).value
        val i = rng.nextInt(sha.length)
        val other = "0123456789abcdef".filter { it != sha[i] }.random(rng)
        val changed = policy.with(Str("sha256"), Str(sha.substring(0, i) + other + sha.substring(i + 1)))
        return payload.with(Str("predicate"), predicate.with(Str("policy"), changed))
    }

    /** The payload with the objects `policy` and `data` of the predicate swapped. */
    private fun swapPolicyData(payload: Obj, predicate: Obj): Value {
        val policy = predicate["policy"] ?: return payload.with(Str("predicate"), predicate)
        val data = predicate["data"] ?: return payload.with(Str("predicate"), predicate)
        return payload.with(Str("predicate"), predicate.with(Str("policy"), data).with(Str("data"), policy))
    }
}
