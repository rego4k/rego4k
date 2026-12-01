package rego4k.decisions.envelopes

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.decisions.errors.DecisionException

class EnvelopeTest {
    /** The example of the DSSE protocol (`protocol.md`). */
    @Test
    fun `the PAE is the encoding of the DSSE protocol`() {
        val envelope = Envelope("http://example.com/HelloWorld", "hello world".toByteArray(), emptyList())
        assertEquals("DSSEv1 29 http://example.com/HelloWorld 11 hello world", String(envelope.pae()))
    }

    @Test
    fun `an envelope keeps its fields in JSON`() {
        val envelope = Envelope.parse(Envelope("t", byteArrayOf(0, 1, -1), listOf(Envelope.Signature("k", byteArrayOf(9)))).json())
        assertEquals("t", envelope.payloadType)
        assertArrayEquals(byteArrayOf(0, 1, -1), envelope.payload)
        assertEquals(listOf("k" to listOf<Byte>(9)), envelope.signatures.map { it.keyId to it.sig.toList() })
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
        )
        for ((text, message) in cases) assertEquals(message, assertThrows<DecisionException> { Envelope.parse(text) }.message, text)
    }
}
