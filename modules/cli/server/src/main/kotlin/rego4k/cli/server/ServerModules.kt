package rego4k.cli.server

import org.http4k.core.Filter
import org.http4k.core.with
import rego4k.cli.decisionsigning.keys.SigningKeyFlags
import rego4k.cli.decisionsigning.keys.TrustFlags
import rego4k.cli.decisionsigning.inclusions.InclusionFlags
import rego4k.server.signing.Inclusions
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.UsageException
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.debugger.DebuggerModule
import rego4k.server.docs.ApiDocs
import rego4k.server.api.UnsafeBuiltins
import rego4k.server.opa.OpaApi
import rego4k.server.shaking.TreeShaking
import rego4k.server.signing.SignedDecisions
import rego4k.server.signing.inputs.SignedInputs
import rego4k.signing.verifier.Principal

/**
 * The modules of the server that the flags of rego4k in a [line] of `rego4k run --server` choose. The server always has
 * OPA's REST API (`OpaApi`). The other modules are rego4k's own:
 * - `--with-docs`: the page of the OpenAPI descriptions at `/openapi` (`ApiDocs`).
 * - `--with-debugger`: the debugger below `/debugger` (`DebuggerModule`).
 * - `--with-shaking`: the dry run of tree shaking at `/v1/shaking`, and its page below `/shaking` (`TreeShaking`).
 * - `--signing-key` and the other flags of `SigningKeyFlags`: the signed decisions at `/v1/signed/data` (`SignedDecisions`).
 * - `--upstream-key` or `--upstream-authority`, and `--signed-input`: the signed inputs that the signed decisions
 *   accept (`SignedInputs`). `--signed-input` is `required` (the default with an upstream trust), `optional` or
 *   `ignored` (the default without an upstream trust).
 * - `--allow-input-in-attestations`, `--dangerously-allow-policy-in-attestations` and
 *   `--dangerously-allow-data-in-attestations`: the values that a signed decision can include (`Inclusions`). Each
 *   dangerous flag shows a part of the bundle to each caller and each reader of a decision (see `InclusionFlags`).
 *   `--include-in-attestations <items>` gives the values of a request with no query parameter `include`.
 * - `--dangerously-allow-unsafe-queries`: a query of a client can call `http.send` on the Query API and the Compile
 *   API (`UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL`). Without it, the server rejects such a query, as OPA does.
 *
 * The constructor reads the flags and the files of the keys. If the flags are not valid together, it throws a [UsageException].
 */
class ServerModules(line: CommandLine) {
    private val docs = line.bool("with-docs")
    private val debugger = line.bool("with-debugger")
    private val shaking = line.bool("with-shaking")
    private val signingKey = SigningKeyFlags.signingKey(line)
    private val signedInputs = signedInputs(line)
    private val inclusions = inclusions(line)
    private val unsafeBuiltins = if (line.bool(UNSAFE_QUERIES)) UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL else UnsafeBuiltins()

    init {
        if (signingKey == null && signedInputs != null) throw UsageException("--upstream-key, --upstream-authority and --signed-input need --signing-key")
        if (signingKey == null && INCLUSION_FLAGS.any { line.texts(it).isNotEmpty() }) {
            throw UsageException("--allow-input-in-attestations, --dangerously-allow-policy-in-attestations, --dangerously-allow-data-in-attestations, --dangerously-allow-calls-in-attestations and --include-in-attestations need --signing-key")
        }
    }

    /** The server with the modules, for the [bundles]. It authenticates nobody: each signed decision names the principal [UNAUTHENTICATED]. */
    fun server(bundles: HostedBundles): DecisionServer {
        val descriptions = listOf("/openapi.json") + if (debugger) listOf("/debugger/openapi.json") else emptyList()
        val modules = listOfNotNull(
            if (docs) ApiDocs.module(descriptions) else null,
            OpaApi.module(bundles, unsafeBuiltins),
            signingKey?.let { SignedDecisions.module(bundles, it, signedInputs = signedInputs, inclusions = inclusions) },
            if (debugger) DebuggerModule.module(bundles) else null,
            if (shaking) TreeShaking.module(bundles) else null,
        )
        val authentication = Filter { next -> { request -> next(request.with(SignedDecisions.principal of UNAUTHENTICATED)) } }
        return DecisionServer(authentication, modules)
    }

    companion object {
        private val UPSTREAMS = TrustFlags("upstream")

        /** The flags of rego4k's own modules. */
        val flags = listOf(
            Flag("with-docs", null, FlagType.Bool),
            Flag("with-debugger", null, FlagType.Bool),
            Flag("with-shaking", null, FlagType.Bool),
            Flag("signed-input", null, FlagType.Choice(listOf("required", "optional", "ignored"))),
            Flag(ALLOW_INPUT, null, FlagType.Bool),
            Flag(INCLUDE, null, FlagType.Text),
            Flag(
                UNSAFE_QUERIES, null, FlagType.Bool,
                "Lets any caller of the Query API and the Compile API call http.send, so a query can make the server send HTTP requests to any host it can " +
                    "reach (SSRF). Safe only when every caller is already trusted. Pair it with a filter on the http.send handler that allows only known hosts.",
            ),
        ) + InclusionFlags.flags + SigningKeyFlags.flags + UPSTREAMS.flags

        /** `--dangerously-allow-unsafe-queries`: a query of a client can call `http.send` on the Query API and the Compile API. */
        private const val UNSAFE_QUERIES = "dangerously-allow-unsafe-queries"

        /** `--allow-input-in-attestations`: a signed decision can include the input. */
        private const val ALLOW_INPUT = "allow-input-in-attestations"

        /** `--include-in-attestations`: the values of a signed decision for a request with no query parameter `include`. */
        private const val INCLUDE = "include-in-attestations"

        /** The flags of the values of a signed decision. */
        private val INCLUSION_FLAGS = listOf(ALLOW_INPUT, INCLUDE) + InclusionFlags.flags.map { it.name }

        /** The values that the signed decisions can include, from the flags of [line]. */
        private fun inclusions(line: CommandLine): Inclusions = Inclusions(
            allowInputInAttestations = line.bool(ALLOW_INPUT),
            dangerouslyAllowPolicyInAttestations = line.bool(InclusionFlags.POLICY.name),
            dangerouslyAllowDataInAttestations = line.bool(InclusionFlags.DATA.name),
            default = InclusionFlags.items(line, INCLUDE, inputFlag = ALLOW_INPUT),
            dangerouslyAllowCallsInAttestations = line.bool(InclusionFlags.CALLS.name),
        )

        /** The principal of each request: the command line authenticates nobody. */
        private val UNAUTHENTICATED = Principal("rego4k", "unauthenticated")

        private fun signedInputs(line: CommandLine): SignedInputs? {
            val upstreams = UPSTREAMS.trust(line)
            return when (val mode = line.text("signed-input") ?: if (upstreams == null) "ignored" else "required") {
                "ignored" -> if (upstreams == null) null else throw UsageException("--signed-input=ignored cannot occur with --upstream-key or --upstream-authority")
                else -> SignedInputs(upstreams ?: throw UsageException("--signed-input=$mode needs --upstream-key or --upstream-authority"), required = mode == "required")
            }
        }
    }
}
