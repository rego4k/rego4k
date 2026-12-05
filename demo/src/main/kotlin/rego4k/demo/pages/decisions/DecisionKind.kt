package rego4k.demo.pages.decisions

import rego4k.demo.pages.DocsLink
import rego4k.demo.pages.DocsLinks

/**
 * A kind of decision of the decision server. Each kind has its own page of the decisions:
 * - The [path] opens the page with the first bundle and its first example. After the path of the page of a policy, it
 *   is the path of the page of the decisions of that policy.
 * - The [label] names the kind, for example in the title of the page.
 * - The [api] is the path of the kind in the REST API of a bundle.
 * - The [docs] of the page are on rego4k.dev.
 */
internal enum class DecisionKind(val path: String, val label: String, val api: String, val docs: DocsLink) {
    /** The decision of the Data API, with no signature. */
    UNSIGNED("/decisions", "Unsigned", "v1/data", DocsLinks.DECISIONS),

    /** The decision as a signed in-toto statement in a DSSE envelope. */
    SIGNED("/signed-decisions", "Signed", "v1/signed/data", DocsLinks.SIGNED_DECISION),
}
