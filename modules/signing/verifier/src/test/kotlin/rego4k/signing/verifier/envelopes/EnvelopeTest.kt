package rego4k.signing.verifier.envelopes

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.signing.verifier.errors.DecisionException

class EnvelopeTest {
    /** The example of the DSSE protocol (`protocol.md`). */
    @Test
    fun `the PAE is the encoding of the DSSE protocol`() {
        val envelope = Envelope("http://example.com/HelloWorld", "hello world".toByteArray(), emptyList())
        assertEquals("DSSEv1 29 http://example.com/HelloWorld 11 hello world", String(envelope.pae()))
    }

    @Test
    fun `an envelope keeps its fields in JSON`() {
        val signatures = listOf(Envelope.Signature("k", byteArrayOf(9), emptyList()), Envelope.Signature("c", byteArrayOf(8), listOf(byteArrayOf(1), byteArrayOf(2, 3))))
        val json = Envelope("t", byteArrayOf(0, 1, -1), signatures).json()
        assertEquals(
            """{"payload":"AAH/","payloadType":"t","signatures":[{"keyid":"k","sig":"CQ=="},{"keyid":"c","sig":"CA==","x5c":["AQ==","AgM="]}]}""",
            json,
        )
        val envelope = Envelope.parse(json)
        assertEquals("t", envelope.payloadType)
        assertArrayEquals(byteArrayOf(0, 1, -1), envelope.payload)
        assertEquals(
            listOf(Triple("k", listOf<Byte>(9), emptyList()), Triple("c", listOf<Byte>(8), listOf(listOf<Byte>(1), listOf<Byte>(2, 3)))),
            envelope.signatures.map { s -> Triple(s.keyId, s.sig.toList(), s.certificates.map { it.toList() }) },
        )
    }

    @Test
    fun `a text that is not an envelope is an error`() {
        val cases = mapOf(
            "{" to "the envelope is not valid JSON: unexpected end of JSON input",
            "[]" to "the envelope is not a JSON object",
            """{"payloadType": "t", "payload": ""}""" to "the envelope has no array signatures",
            """{"payload": "", "signatures": []}""" to "the envelope has no string payloadType",
            """{"payloadType": "t", "payload": "%", "signatures": []}""" to "the payload of the envelope is not valid base64",
            """{"payloadType": "t", "payload": "", "signatures": [1]}""" to "a signature of the envelope is not a JSON object",
            """{"payloadType": "t", "payload": "", "signatures": [{"sig": "", "x5c": "AQ=="}]}""" to "the x5c of a signature is not an array",
            """{"payloadType": "t", "payload": "", "signatures": [{"sig": "", "x5c": [1]}]}""" to "the x5c of the envelope is not a string",
        )
        for ((text, message) in cases) assertEquals(message, assertThrows<DecisionException> { Envelope.parse(text) }.message, text)
    }
}
