package rego4k.demo.pages.decisions

import kotlinx.html.FlowContent
import kotlinx.html.InputType
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.textArea
import kotlinx.html.title
import rego4k.server.signing.Inclusions
import rego4k.signing.verifier.inclusions.Inclusion

/**
 * The controls of a signed decision: the field of the signed input if the server accepts a [signedInput] (see
 * [signedInputField]), and the choice of the values (see [valuesChoice]).
 */
internal fun FlowContent.signingControls(signedInput: Boolean) {
    if (signedInput) signedInputField()
    valuesChoice()
}

/**
 * The field of the signed input, in the signal [SIGNED_INPUT]: the DSSE envelope with which an upstream signed the
 * input, for example the output of `rego4k sign-input`. The page sends it with the input to the signed decisions, and
 * the signed decision holds it. If the field is empty, the server signs a decision with no signed input.
 */
private fun FlowContent.signedInputField() {
    h2 {
        label {
            htmlFor = "signed-input"
            +"Signed input (DSSE envelope, optional)"
        }
    }
    textArea(classes = "signed-input") {
        id = "signed-input"
        rows = "4"
        placeholder = "The envelope of rego4k sign-input, for the input above and the entrypoint of the decision"
        attributes["data-bind"] = SIGNED_INPUT
    }
}

/**
 * The choice of the values of the signed decision, in the signal [VALUES]: the hashes only, or the values of the items of
 * [DEMO_INCLUSIONS] too. A note says why the demo never includes the data.
 */
private fun FlowContent.valuesChoice() {
    val allowed = Inclusion.text(DEMO_INCLUSIONS.allowed)
    div("values-choice") {
        id = "values-choice"
        h2 { +"Values of the signed decision" }
        p("choices") {
            label("switch") {
                input(InputType.radio, name = VALUES) {
                    id = "values-hashes"
                    value = ""
                    attributes["data-bind"] = VALUES
                }
                +" Hashes only"
            }
            label("switch") {
                title = "Ask the server with ?include=$allowed"
                input(InputType.radio, name = VALUES) {
                    id = "values-included"
                    value = allowed
                    attributes["data-bind"] = VALUES
                }
                +" With values: the input and the policy source"
            }
        }
        p("note") {
            id = "values-note"
            +"The demo can include the input, because you sent it, and the policy source, because its pages show each policy to "
            +"every visitor. It does not allow the data. The demo is public, and the data of a real server can hold secrets, for "
            +"example user lists or keys. With dangerouslyAllowDataInAttestations, everyone who can get or read a decision sees all of it."
        }
    }
}

/**
 * The values that a signed decision of the demo can include: the input and the policy source. The pages of the demo show
 * each policy to every visitor, so the demo turns on `dangerouslyAllowPolicyInAttestations`. The demo is public too, so it does
 * not turn on `dangerouslyAllowDataInAttestations`: a server with real data must not show it to each visitor.
 */
internal val DEMO_INCLUSIONS = Inclusions(allowInputInAttestations = true, dangerouslyAllowPolicyInAttestations = true)

/**
 * The signal of the choice of the values of the signed decision on the page of the signed decisions: "" for the hashes only,
 * or the items of [DEMO_INCLUSIONS] for the query parameter `include`.
 */
internal const val VALUES = "values"

/** The signal of the signed input of an upstream on the page of the signed decisions: a DSSE envelope, or "" for none. */
internal const val SIGNED_INPUT = "signedInput"

/** The signal of the DSSE envelope of the last signed decision on the page of the signed decisions, or "" if there is none. */
internal const val ENVELOPE = "envelope"
