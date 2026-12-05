# site/examples-spring-boot

A Java Spring Boot application that mounts rego4k's http4k server modules (`OpaApi`, `ApiDocs`, `TreeShaking` and
`DebuggerModule`) behind a Jakarta Servlet via `http4k-bridge-servlet`, alongside standard Spring MVC controllers.

## Why it is a separate module

Spring Boot brings Tomcat, Spring MVC and its starter dependencies. Keeping it in its own module avoids adding
Spring Boot to `site/examples` and lets Java readers see a self-contained Spring Boot setup. The build does not
publish the module.
