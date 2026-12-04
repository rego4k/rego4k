package rego4k.examples.builtins

import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.bool
import rego4k.builtins.str
import rego4k.engines.standard
import rego4k.full.all
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.re2.Re2Engine
import rego4k.stdlib.regex.JavaRegexEngine
import rego4k.stdlib.stdlib
import rego4k.values.Str

/** Makes an engine with each set of builtins: the sets of OPA's library, and builtins of your own. */
fun builtinSets() {
    // example builtins-sets
    Rego.standard(Re2Engine)                                                     // the pure builtins of OPA's library, with OPA's regex engine
    Rego.standard(JavaRegexEngine)                                               // java.util.regex: no dependency, but it differs from OPA
    Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided)             // and the provided builtins (rego4k-builtins-stdlib-provided)
    Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure)   // and the impure builtins (rego4k-builtins-stdlib-impure)
    Rego(Builtins.stdlib.all(Re2Engine))                                         // all the builtins of OPA's library (rego4k-builtins-stdlib)
    Rego(Builtins.stdlib.pure(Re2Engine) + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })   // and one of your own
    Rego(Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))   // only your own
    // example end
}

/** Makes an engine with the builtins of each kind: pure, provided and impure. */
fun builtinKinds() {
    // example builtins-kinds
    Rego.standard(Re2Engine)                                                     // time.now_ns() fails: add Builtins.stdlib.provided
    Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided)             // the results can be reproduced
    Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure)   // OPA's library, without the yaml.* builtins
    Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, pure = true)   // rejects each impure builtin when the builtins are registered
    // example end
}
