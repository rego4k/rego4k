Some builtins in Rego are pure functions that always return the same output for the same input. A Rego policy that only
uses these builtins also returns the same result for the same input.

Other builtins return values provided by the runtime, like `time.now_ns`. If we record these values during execution, 
then re-running the policies with the recorded values later will produce the same result.

Other builtins like `http.send` depend on data from external systems the server does not control, like http endpoints. 

Some builtins return a different result every time, like `rand.intn`.

rego4k takes these distinctions seriously. In rego4k, each builtin is **pure**, **provided** or **impure**. The stdlib 
builtins, and builtins you author yourself, must declare which category they belong in. 

You can restrict a policy execution to the builtins whose results can be reproduced. 

OPA _can_ limit a policy to a list of builtins by name, in a capabilities file. But this obscures intent, requires
maintenance as the standard builtins change over time, and doesn't not cover custom builtins.