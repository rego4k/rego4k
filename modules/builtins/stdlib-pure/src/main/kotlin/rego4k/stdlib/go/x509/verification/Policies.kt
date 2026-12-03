package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.optins.Rego4kVolatile

// crypto/x509's check of the certificate policies (RFC 9618, a policy graph). A policy is the text of the DER of its OID.

/** The DER of the OID 2.5.29.32.0, `anyPolicy`. */
private val ANY_POLICY = String(byteArrayOf(0x55, 0x1d, 0x20, 0x00), Charsets.ISO_8859_1)

private fun policy(der: ByteArray) = String(der, Charsets.ISO_8859_1)

/** A node of the policy graph: a valid policy, the expected policies of its children, its parents and its children. */
private class PolicyNode(val validPolicy: String, parents: Collection<PolicyNode>) {
    var expectedPolicySet: List<String> = listOf(validPolicy)
    val parents = LinkedHashSet<PolicyNode>()
    val children = LinkedHashSet<PolicyNode>()

    init {
        for (parent in parents) {
            parent.children += this
            this.parents += parent
        }
    }
}

/** crypto/x509's `policyGraph`: a stratum of nodes for each depth, with a node `anyPolicy` at depth 0. */
private class PolicyGraph {
    val strata = arrayListOf(linkedMapOf(ANY_POLICY to PolicyNode(ANY_POLICY, emptyList())))
    private var parentIndex = LinkedHashMap<String, MutableList<PolicyNode>>()
    var depth = 0
        private set

    fun insert(node: PolicyNode) {
        strata[depth][node.validPolicy] = node
    }

    fun parentsWithExpected(expected: String): List<PolicyNode> = if (depth == 0) emptyList() else parentIndex[expected].orEmpty()

    fun parentWithAnyPolicy(): PolicyNode? = if (depth == 0) null else strata[depth - 1][ANY_POLICY]

    fun parents(): Collection<PolicyNode> = if (depth == 0) emptyList() else strata[depth - 1].values

    fun leaves(): Map<String, PolicyNode> = strata[depth]

    fun leafWithPolicy(policy: String): PolicyNode? = strata[depth][policy]

    fun deleteLeaf(policy: String) {
        val node = strata[depth][policy] ?: return
        node.parents.forEach { it.children -= node }
        node.children.forEach { it.parents -= node }
        strata[depth] -= policy
    }

    /** The nodes that are not `anyPolicy` and that have only the parent `anyPolicy`. */
    fun validPolicyNodes(): List<PolicyNode> = (depth downTo 0).flatMap { i ->
        strata[i].values.filter { n -> n.validPolicy != ANY_POLICY && n.parents.size == 1 && n.parents.first().validPolicy == ANY_POLICY }
    }

    /** Deletes each node above the leaves and below the root that has no children. */
    fun prune() {
        for (i in depth - 1 downTo 1) {
            for (node in strata[i].values.toList()) {
                if (node.children.isEmpty()) {
                    node.parents.forEach { it.children -= node }
                    strata[i] -= node.validPolicy
                }
            }
        }
    }

    fun incrDepth() {
        parentIndex = LinkedHashMap()
        for (node in strata[depth].values) {
            for (expected in node.expectedPolicySet) parentIndex.getOrPut(expected) { ArrayList() } += node
        }
        depth++
        strata += linkedMapOf()
    }
}

/**
 * crypto/x509's `policiesValid` with the options of OPA: the user policy set is `anyPolicy`, and the options do not
 * inhibit `anyPolicy` or policy mappings, and do not require an explicit policy. The [chain] has the leaf first.
 */
@Rego4kVolatile fun policiesValid(chain: List<Certificate>): Boolean {
    if (chain.size == 1) return true
    val n = chain.size - 1
    var graph: PolicyGraph? = PolicyGraph()
    var inhibitAnyPolicy = n + 1L
    var explicitPolicy = n + 1L
    var policyMapping = n + 1L

    for (i in n - 1 downTo 0) {
        val cert = chain[i]
        val extensions = cert.extensions
        val isSelfSigned = cert.rawIssuer.contentEquals(cert.rawSubject)
        val certPolicies = extensions.policies.orEmpty().map(::policy)
        if (certPolicies.isEmpty()) graph = null
        if (explicitPolicy == 0L && graph == null) return false

        if (graph != null) {
            graph.incrDepth()
            for (p in certPolicies) {
                if (p == ANY_POLICY) continue
                val parents = graph.parentsWithExpected(p).ifEmpty { listOfNotNull(graph.parentWithAnyPolicy()) }
                if (parents.isNotEmpty()) graph.insert(PolicyNode(p, parents))
            }
            if (ANY_POLICY in certPolicies && (inhibitAnyPolicy > 0 || (n - i < n && isSelfSigned))) {
                val missing = LinkedHashMap<String, MutableList<PolicyNode>>()
                val leaves = graph.leaves()
                for (parent in graph.parents()) {
                    for (expected in parent.expectedPolicySet) {
                        if (leaves[expected] == null) missing.getOrPut(expected) { ArrayList() } += parent
                    }
                }
                for ((p, parents) in missing) graph.insert(PolicyNode(p, parents))
            }
            graph.prune()

            if (i != 0 && extensions.policyMappings.isNotEmpty()) {
                val mappings = LinkedHashMap<String, MutableList<String>>()
                for ((issuerDer, subjectDer) in extensions.policyMappings) {
                    val issuer = policy(issuerDer)
                    val subject = policy(subjectDer)
                    if (policyMapping > 0) {
                        if (issuer == ANY_POLICY || subject == ANY_POLICY) return false
                        mappings.getOrPut(issuer) { ArrayList() } += subject
                    } else {
                        graph.deleteLeaf(issuer)
                    }
                }
                graph.prune()
                for ((issuer, subjectPolicies) in mappings) {
                    val matching = graph.leafWithPolicy(issuer)
                    if (matching != null) {
                        matching.expectedPolicySet = subjectPolicies
                    } else {
                        val any = graph.leafWithPolicy(ANY_POLICY) ?: continue
                        graph.insert(PolicyNode(issuer, listOf(any)).also { it.expectedPolicySet = subjectPolicies })
                    }
                }
            }
        }

        if (i != 0) {
            if (!isSelfSigned) {
                if (explicitPolicy > 0) explicitPolicy--
                if (policyMapping > 0) policyMapping--
                if (inhibitAnyPolicy > 0) inhibitAnyPolicy--
            }
            // A constraint of the certificate lowers the counter. A negative value is not a constraint.
            extensions.requireExplicitPolicy?.takeIf { it in 0 until explicitPolicy }?.let { explicitPolicy = it }
            extensions.inhibitPolicyMapping?.takeIf { it in 0 until policyMapping }?.let { policyMapping = it }
            extensions.inhibitAnyPolicy?.takeIf { it in 0 until inhibitAnyPolicy }?.let { inhibitAnyPolicy = it }
        }
    }

    if (explicitPolicy > 0) explicitPolicy--
    if (chain[0].extensions.requireExplicitPolicy == 0L) explicitPolicy = 0

    val validPolicyNodes = graph?.let { g -> g.validPolicyNodes() + listOfNotNull(g.leafWithPolicy(ANY_POLICY)) }.orEmpty()
    // The user policy set is anyPolicy, so the user constrained policy set is the authority constrained policy set.
    return explicitPolicy != 0L || validPolicyNodes.isNotEmpty()
}
