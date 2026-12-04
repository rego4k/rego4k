package rego4k.examples.builtins

import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.bool
import rego4k.builtins.str
import rego4k.engines.standard
import rego4k.full.stdlib
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.re2.Re2Engine
import rego4k.stdlib.regex.JavaRegexEngine
import rego4k.stdlib.stdlib
import rego4k.values.Str

/** Makes an engine with each set of builtins: the sets of OPA's library, and builtins of your own. */
fun builtinSets() {
    // example builtins-sets
    // the pure builtins of OPA's library, with OPA's regex engine
    Rego.standard(Re2Engine)
    // java.util.regex: no dependency, but it differs from OPA
    Rego.standard(JavaRegexEngine)
    // and the provided builtins (rego4k-builtins-stdlib-provided)
    Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib)
    // and the impure builtins (rego4k-builtins-stdlib-impure)
    Rego(
        Builtins.Pure.stdlib(Re2Engine) +
            Builtins.Provided.stdlib +
            Builtins.Impure.stdlib,
    )
    // all the builtins of OPA's library (rego4k-builtins-stdlib)
    Rego(Builtins.stdlib(Re2Engine))
    // and one of your own
    Rego(
        Builtins.Pure.stdlib(Re2Engine) +
            Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") },
    )
    // only your own
    Rego(
        Builtins.of(
            Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] },
        ),
    )
    // example end
}

/** Makes an engine with the builtins of each kind: pure, provided and impure. */
fun builtinKinds() {
    // example builtins-kinds
    // time.now_ns() fails: add Builtins.Provided.stdlib
    Rego.standard(Re2Engine)
    // the results can be reproduced
    Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib)
    // OPA's library, without the yaml.* builtins
    Rego(
        Builtins.Pure.stdlib(Re2Engine) +
            Builtins.Provided.stdlib +
            Builtins.Impure.stdlib,
    )
    // rejects each impure builtin when the builtins are registered
    Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, pure = true)
    // example end
}
