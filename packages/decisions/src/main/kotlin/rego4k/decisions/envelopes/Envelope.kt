package rego4k.decisions.envelopes

import rego4k.decisions.errors.DecisionException
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*
import java.util.Base64

/**
 * A DSSE envelope (Dead Simple Signing Envelope, https://github.com/secure-systems-lab/dsse): a [payload] of the type
 * [payloadType], and the [signatures] of the payload. Each signature covers the [pae] of the payload, not the JSON of
 * the envelope. The JSON form has the payload and each signature in standard base64:
 * ```
 * {"payload": "eyJfdHlwZSI6...", "payloadType": "application/vnd.in-toto+json", "signatures": [{"keyid": "k1", "sig": "MEUCIQ..."}]}
 * ```
 */
class Envelope(val payloadType: String, val payload: ByteArray, val signatures: List<Signature>) {
    /** One signature: the [keyId] of the key that made it, and the bytes [sig]. */
    class Signature(val keyId: String, val sig: ByteArray)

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
            "signatures" to Arr(signatures.map { Obj.of("keyid" to Str(it.keyId), "sig" to Str(base64.encodeToString(it.sig))) }),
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
                bytes(envelope, "payload"),
                signatures.map { s ->
                    val signature = s as? Obj ?: throw DecisionException("a signature of the envelope is not a JSON object")
                    Signature((signature["keyid"] as? Str)?.value.orEmpty(), bytes(signature, "sig"))
                },
            )
        }

        private fun string(o: Obj, name: String): String = (o[name] as? Str)?.value ?: throw DecisionException("the envelope has no string $name")

        private fun bytes(o: Obj, name: String): ByteArray = try {
            Base64.getDecoder().decode(string(o, name))
        } catch (e: IllegalArgumentException) {
            throw DecisionException("the $name of the envelope is not valid base64", e)
        }
    }
}
