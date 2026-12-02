package rego4k.server.api

import com.ubertob.kondor.json.JAny
import com.ubertob.kondor.json.JsonStyle
import com.ubertob.kondor.json.array
import com.ubertob.kondor.json.jsonnode.JsonNodeObject
import com.ubertob.kondor.json.str
import org.http4k.format.autoBody

/** The body of the list of the bundles of a server: `{"bundles": [...]}`. */
internal data class BundleList(val bundles: List<BundleSummary>)

/** A bundle in a [BundleList]: its name, the revision of its manifest, if it has one, and its hash (see `Bundle.hash`). */
internal data class BundleSummary(val name: String, val revision: String?, val sha256: String)

/** The body of the list of the bundles, with a Kondor converter. */
internal val bundleList = JBundleList.autoBody("The bundles of the server", renderStyle = JsonStyle.compact).toLens()

private object JBundleList : JAny<BundleList>() {
    private val bundles by array(JBundleSummary, BundleList::bundles)

    override fun JsonNodeObject.deserializeOrThrow() = BundleList(+bundles)
}

private object JBundleSummary : JAny<BundleSummary>() {
    private val name by str(BundleSummary::name)
    private val revision by str(BundleSummary::revision)
    private val sha256 by str(BundleSummary::sha256)

    override fun JsonNodeObject.deserializeOrThrow() = BundleSummary(+name, +revision, +sha256)
}
