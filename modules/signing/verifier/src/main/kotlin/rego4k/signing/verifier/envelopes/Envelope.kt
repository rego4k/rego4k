package rego4k.signing.verifier.envelopes

import rego4k.signing.verifier.errors.DecisionException
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*
import java.util.Base64

/**
 * A DSSE envelope (Dead Simple Signing Envelope, https://github.com/secure-systems-lab/dsse): a [payload] of the type
 * [payloadType], and the [signatures] of the payload. Each signature covers the [pae] of the payload, not the JSON of
 * the envelope. The JSON form has the payload and each signature in standard base64:
 * ```
 * {"payload": "eyJfdHlwZSI6...", "payloadType": "application/vnd.in-toto+json",
 *  "signatures": [{"keyid": "k1", "sig": "MEUCIQ...", "x5c": ["MIIBszCCAVmgAwIBAgI...", "MIIBjDCCATKgAwIBAgI..."]}]}
 * ```
 * DSSE has no field for a certificate. The field `x5c` of a signature holds the certificate chain of its key, as the
 * `x5c` header of a JWS does (RFC 7515): the DER form of each certificate in standard base64, the certificate of the key
 * first. The envelope has the field only if the chain has a certificate. DSSE tools, for example cosign, ignore it.
 */
class Envelope(val payloadType: String, val payload: ByteArray, val signatures: List<Signature>) {
    /** One signature: the [keyId] of the key that made it, the bytes [sig], and the DER [certificates] of the key (`x5c`). */
    class Signature(val keyId: String, val sig: ByteArray, val certificates: List<ByteArray>)

    /**
     * The pre-authentication encoding (PAE) of the payload, the bytes that each signature covers:
     * `DSSEv1 <length of the type> <type> <length of the payload> <payload>`. Each length is the number of bytes, in decimal.
     * The type is part of the signed bytes, so a signature of one type of payload cannot verify a payload of an other type.
     */
    fun pae(): ByteArray {
        val type = payloadType.toByteArray()
        return "DSSEv1 ${type.size} $payloadType ${payload.size} ".toByteArray() + payload
    }

    fun json(): String = JsonWriter.write(
        Obj.of(
            "payloadType" to Str(payloadType),
            "payload" to Str(base64.encodeToString(payload)),
            "signatures" to Arr(
                signatures.map { s ->
                    val x5c = if (s.certificates.isEmpty()) emptyList() else listOf("x5c" to Arr(s.certificates.map { Str(base64.encodeToString(it)) }))
                    Obj.of("keyid" to Str(s.keyId), "sig" to Str(base64.encodeToString(s.sig)), *x5c.toTypedArray())
                },
            ),
        ),
    ).toString()

    companion object {
        private val base64 = Base64.getEncoder()

        /** The envelope in the JSON [text]. If the text is not a DSSE envelope, this function throws a [DecisionException]. */
        fun parse(text: String): Envelope {
            val json = try {
                JsonReader.parse(text)
            } catch (e: JsonReader.JsonError) {
                throw DecisionException("the envelope is not valid JSON: ${e.message}", e)
            }
            val envelope = json as? Obj ?: throw DecisionException("the envelope is not a JSON object")
            val signatures = envelope["signatures"] as? Arr ?: throw DecisionException("the envelope has no array signatures")
            return Envelope(
                string(envelope, "payloadType"),
                bytes(envelope["payload"], "payload"),
                signatures.map { s ->
                    val signature = s as? Obj ?: throw DecisionException("a signature of the envelope is not a JSON object")
                    val x5c = signature["x5c"] ?: Arr.EMPTY
                    val certificates = (x5c as? Arr)?.map { bytes(it, "x5c") } ?: throw DecisionException("the x5c of a signature is not an array")
                    Signature((signature["keyid"] as? Str)?.value.orEmpty(), bytes(signature["sig"], "sig"), certificates)
                },
            )
        }

        private fun string(o: Obj, name: String): String = (o[name] as? Str)?.value ?: throw DecisionException("the envelope has no string $name")

        /** The bytes of the base64 string [value] of the field [name]. */
        private fun bytes(value: Value?, name: String): ByteArray = try {
            Base64.getDecoder().decode((value as? Str)?.value ?: throw DecisionException("the $name of the envelope is not a string"))
        } catch (e: IllegalArgumentException) {
            throw DecisionException("the $name of the envelope is not valid base64", e)
        }
    }
}
