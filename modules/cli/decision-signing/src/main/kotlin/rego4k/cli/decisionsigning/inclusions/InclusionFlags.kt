package rego4k.cli.decisionsigning.inclusions

import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.UsageException
import rego4k.signing.verifier.inclusions.Inclusion

/**
 * The flags that allow the values of a signed decision (see `Inclusion`). The input is not dangerous, because the caller
 * has it. The data and the policy source are dangerous, so each needs its own flag with a name that says so:
 * - `--dangerously-allow-data-in-attestations`: a signed decision can include the data that the query got. Each reader
 *   of the decision, and each caller of a server, then sees all of the data: for example the lists of users, the
 *   limits, or the keys and tokens in the data files. Use it only if each reader may see all of the data, or if the
 *   data holds nothing secret.
 * - `--dangerously-allow-policy-in-attestations`: a signed decision can include the source of the policy, the `.rego`
 *   files and the `.manifest`. Each reader of the decision, and each caller of a server, then sees the whole policy,
 *   with its rules, its exceptions and each name, limit or address in the Rego. Use it only if the policy has nothing
 *   confidential.
 * - `--dangerously-allow-calls-in-attestations`: the signer records the calls of impure builtins, for example the
 *   responses of `http.send`, and a signed decision can include the record. Each reader of the decision then sees what
 *   those calls got, with the credentials of the signer. The record never holds an `Authorization` header, a cookie, the
 *   query of a URL or the key of a signed token.
 */
object InclusionFlags {
    /** `--dangerously-allow-data-in-attestations`: a signed decision can include the data. */
    val DATA = Flag(
        "dangerously-allow-data-in-attestations", null, FlagType.Bool,
        "Lets a signed decision include all the data that the query got. Anyone who can get or read a decision then sees it, for example user lists, " +
            "limits or keys in your data files. Safe only if all of them may see all of the data.",
    )

    /** `--dangerously-allow-policy-in-attestations`: a signed decision can include the policy source. */
    val POLICY = Flag(
        "dangerously-allow-policy-in-attestations", null, FlagType.Bool,
        "Lets a signed decision include the Rego source of the policy. Anyone who can get or read a decision then sees your rules, their exceptions, " +
            "and each name or limit in them. Safe only if your Rego is not confidential.",
    )

    /** `--dangerously-allow-calls-in-attestations`: the signer records the calls of impure builtins, and a decision can include them. */
    val CALLS = Flag(
        "dangerously-allow-calls-in-attestations", null, FlagType.Bool,
        "Records the calls of impure builtins, such as the responses of http.send, so that a signed decision can include them and be reproduced. " +
            "Anyone who can get or read a decision then sees what those calls got with your credentials, for example a response of an internal service. " +
            "Authorization headers, cookies, URL queries and signing keys are never recorded. Safe only if all of them may see those responses.",
    )

    /** The flags that allow the dangerous values. */
    val flags = listOf(DATA, POLICY, CALLS)

    /**
     * The items in the values of the flag [flag] of [line], a list with commas, for example `--include input,policy`.
     * The flag can occur more than one time. If an item is not known, or if [line] does not allow it, this function
     * throws a [UsageException]. The data and the policy need their flags of [flags]. If [inputFlag] is not null, the
     * input needs that flag. Else the input is always allowed.
     */
    @JvmOverloads fun items(line: CommandLine, flag: String, inputFlag: String? = null): Set<Inclusion> {
        val items = try {
            Inclusion.parse(line.texts(flag).joinToString(","))
        } catch (e: IllegalArgumentException) {
            throw UsageException("--$flag: ${e.message}")
        }
        if (Inclusion.INPUT in items && inputFlag != null && !line.bool(inputFlag)) throw UsageException("--$flag=input needs --$inputFlag")
        if (Inclusion.DATA in items && !line.bool(DATA.name)) throw UsageException("--$flag=data needs --${DATA.name}")
        if (Inclusion.POLICY in items && !line.bool(POLICY.name)) throw UsageException("--$flag=policy needs --${POLICY.name}")
        if (Inclusion.CALLS in items && !line.bool(CALLS.name)) throw UsageException("--$flag=calls needs --${CALLS.name}")
        return items
    }
}
