package rego4k.stdlib.cryptography

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.stdlib.keys.Keys
import rego4k.values.*
import java.security.interfaces.ECPrivateKey

/** The tests of the key and certificate functions of [X509] and [KeyPairs]. The key and the certificate are only for tests. */
class CryptographyTest {
    private val keyPem = """
        -----BEGIN PRIVATE KEY-----
        MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgw1qJ9MUSxoijXQDE
        7c2tpJzvPriEs5Spd5dKB5Bk4xqhRANCAARuuta9g41P7+wyXCLOXSv0fj5BeF3S
        wmo/Yl1Pzkkr5SiF6YG+nbWYPr4FGgJYMnH46H+eP86nKMAu1JnOO0Ia
        -----END PRIVATE KEY-----
    """.trimIndent()

    private val certificatePem = """
        -----BEGIN CERTIFICATE-----
        MIIBdTCCARugAwIBAgIUHN866IQAEnPZeT5NE42i9bYMTAgwCgYIKoZIzj0EAwIw
        DzENMAsGA1UEAwwEdGVzdDAgFw0yNjEyMDMwODA2NDRaGA8yMTI2MTEwOTA4MDY0
        NFowDzENMAsGA1UEAwwEdGVzdDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABG66
        1r2DjU/v7DJcIs5dK/R+PkF4XdLCaj9iXU/OSSvlKIXpgb6dtZg+vgUaAlgycfjo
        f54/zqcowC7Umc47QhqjUzBRMB0GA1UdDgQWBBSiI8PWWo4Uq5TqaOVQzLU137wu
        eTAfBgNVHSMEGDAWgBSiI8PWWo4Uq5TqaOVQzLU137wueTAPBgNVHRMBAf8EBTAD
        AQH/MAoGCCqGSM49BAMCA0gAMEUCIAIprXlYjOGLDZusKxwTR6moIVVTXDIER0yG
        7I2chgfpAiEAl92Ez3Go0NCHTsbgHV8S79661YXz+qn6MI3cO68Pyvw=
        -----END CERTIFICATE-----
    """.trimIndent()

    @Test
    fun `privateKeysFromPem and privateKeyJwk give the JWK of an EC key`() {
        val key = X509.privateKeysFromPem(keyPem).single()
        val jwk = X509.privateKeyJwk(key)
        assertEquals(Str("EC"), jwk[Str("kty")])
        assertEquals(Str("P-256"), jwk[Str("crv")])
    }

    @Test
    fun `parsePrivateKey reads PKCS 8`() {
        val der = Keys.pemBlocks(keyPem).single().bytes
        assertEquals(true, KeyPairs.parsePrivateKey(der) is ECPrivateKey)
    }

    @Test
    fun `x509KeyPair gives the leaf certificate, and certificateValue adds the URI strings`() {
        val pair = KeyPairs.x509KeyPair(certificatePem, keyPem)
        val certificate = X509.parseCerts(certificatePem).single()
        assertEquals(certificate.value, pair[Str("Leaf")])
        assertEquals(Null, (X509.certificateValue(certificate) as Obj)[Str("URIStrings")])
    }
}
