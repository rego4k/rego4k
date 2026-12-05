package rego4k.demo.verifications

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.dd
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.dt
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.span
import kotlinx.html.title
import kotlinx.html.UL
import kotlinx.html.DL
import kotlinx.html.ul
import rego4k.debugger.components.on
import rego4k.debugger.models.Action
import rego4k.signing.verifier.Decision
import java.util.Base64

/**
 * The element `verification` below the signed decision: the button that [verify]s the envelope, and the [result] of
 * the last verification, or null before the first one, or the [error] that stopped the verification. The result shows the facts of the decision, the checks of the
 * digests, the files of the decision and the cosign command that verifies them.
 */
internal fun FlowContent.verification(verify: Action, result: Verification?, error: String? = null) {
    div("verification") {
        id = "verification"
        p("actions") {
            button {
                id = "verify"
                title = "Verify the signature and the certificate chain of the envelope, and compare its digests"
                on(verify)
                +"Verify"
            }
            if (result == null && error == null) span("hint") { +"Verify the envelope with rego4k-signing-verifier and the root certificate of the demo." }
        }
        error?.let { p("text-error") { id = "verification-result"; +it } }
        when (result) {
            null -> {}
            is Verification.Invalid -> p("text-error") { id = "verification-result"; +"Not valid: ${result.reason}" }
            is Verification.Valid -> valid(result)
        }
        result?.let { cosign(it) }
    }
}

/** The facts of a [valid][Verification.Valid] decision, and the checks of its digests. */
private fun FlowContent.valid(result: Verification.Valid) {
    p("verified") {
        id = "verification-result"
        +"Valid: the signature verifies with the certificate chain of the signature, and the chain leads to the root certificate of the demo."
    }
    dl("facts") {
        id = "verification-facts"
        fact("Key ID", result.signer.keyId)
        result.signer.certificateChain?.let { fact("Certificate", it.leaf.subjectX500Principal.name) }
        fact("Principal", result.decision.principal?.let { "${it.subject} (issuer ${it.issuer})" } ?: "none")
        fact("Timestamp", result.decision.timestamp.toString())
        fact("Predicate type", Decision.PREDICATE_TYPE)
        fact("Values", result.decision.included.items.joinToString(", ") { it.id }.ifEmpty { "none: hashes only" })
    }
    ul("digests") {
        id = "digests"
        for (check in result.digests) {
            li(if (check.matches) "match" else "mismatch") {
                span("name") { +"${check.name} sha256 " }
                code { +check.digest.take(16) }
                +if (check.matches) " is the digest of ${check.source}." else " is not the digest of ${check.source}."
            }
        }
    }
}

private fun DL.fact(name: String, value: String) {
    dt { +name }
    dd { code { +value } }
}

/** The files of the decision and the command of cosign v2 that verifies them, as `CosignTest` runs it. */
private fun FlowContent.cosign(result: Verification) {
    h3 { +"Verify with cosign" }
    p {
        +"Download the files, and run the command with cosign v2. The input file holds the canonical JSON form of the input, "
        +"because cosign compares its SHA-256 with the digest of the subject."
    }
    ul("downloads") {
        id = "downloads"
        download("decision.json", "application/json", result.envelope)
        download("input.json", "application/json", result.canonicalInput)
        download("demo.pub", "application/x-pem-file", DemoKeys.publicKey)
    }
    pre("command") {
        id = "cosign-command"
        +COSIGN_COMMAND
    }
}

/** A link that downloads the [text] as the file [name], from a `data:` URL. The server keeps no file. */
private fun UL.download(name: String, type: String, text: String) {
    li {
        a("data:$type;base64,${Base64.getEncoder().encodeToString(text.toByteArray())}") {
            id = "download-${name.replace('.', '-')}"
            attributes["download"] = name
            +name
        }
    }
}

/** The command of cosign v2 that verifies a decision of the demo with its public key and no transparency log. */
internal val COSIGN_COMMAND = """
    cosign verify-blob-attestation --key demo.pub --signature decision.json \
      --type ${Decision.PREDICATE_TYPE} --insecure-ignore-tlog=true input.json
""".trimIndent()
