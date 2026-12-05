# Guides

Each guide starts from something you might already have, like an OPA sidecar or a set of Rego tests, and takes you to
something that works.

- **[Use rego4k in an existing application](/guides/library/).** If your service is calling an OPA sidecar, you can
  evaluate the same policies in-process instead.
- **[Use rego4k from Java](/guides/java/).** Call the engine, build values, write custom builtins, run Rego tests in
  JUnit and mount rego4k's http4k routes in Spring Boot.
- **[Build a custom decision server](/guides/server/).** If other services call OPA's REST API, you can serve the same
  API from your own application, with only the parts you need.
- **[Test your Rego with JUnit](/guides/junit/).** Run your Rego tests right next to your Kotlin tests, in Gradle, Maven
  and the IDE.
- **[The debugger and the demo](/guides/debugger/).** Step through a policy in your browser, then put the debugger in
  your own application.

If you're looking for the details of a particular part, they're in the [docs](/docs/).
