You can restrict an engine to the builtins whose results can be reproduced. OPA can limit a policy to a list of builtins by name, in a capabilities file.

In rego4k, each builtin is **pure**, **provided** or **impure**, and the kind is part of its type. Thus a builtin that you write, or one from a third-party library, declares its kind, and the restriction applies to it too.

- **Impure:** `Rego(builtins, pure = true)` refuses an impure builtin, such as `http.send` or `rand.intn`. The engine does not compile a policy that calls one.
- **Provided:** a provided builtin, such as `time.now_ns`, reads a value that the runtime gives. The query **records** each such value.

So a year after a decision, you can evaluate the query again with the same values, and get the **same result**.

**Replace it:** give `Rego` its `clock`, a `java.time.InstantSource`. A fixed clock gives a test the same time on each run.
