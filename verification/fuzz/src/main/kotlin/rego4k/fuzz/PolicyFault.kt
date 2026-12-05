package rego4k.fuzz

import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.targets.Verdict

/**
 * The [case] has the [actual] result, but its property expects the [expected] result. Each result is text that starts
 * with its name, for example `the shaken bundle: [{}]`. The [signature] says what is wrong without names and values.
 */
class PolicyFault(
    override val kind: String,
    override val signature: String,
    private val case: FuzzCase,
    private val expected: String,
    private val actual: String,
) : Verdict.Broken {
    /** The two results have a [difference]. The first engine of the difference gives the [actual] result. */
    constructor(difference: Difference, case: FuzzCase, expected: String, actual: String) :
        this(difference.kind.name, difference.signature, case, "$expected: ${difference.opa}", "$actual: ${difference.rego4k}")

    override val outcomes get() = "$expected\n$actual"
    override val reproduction get() = "cases:\n" + caseYaml(case, listOf("expected, as $expected", "but $actual"))
}
