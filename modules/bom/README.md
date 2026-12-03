# rego4k-bom

`rego4k-bom` is a Maven BOM (a bill of materials) for the modules of rego4k. It names the same version for each module
in `modules`. Import it, and then declare the rego4k modules without a version. The modules then always have the same
version.

The build makes the list of modules from the directories in `modules`. Thus a new module is in the BOM with no change
to the BOM. A module with `published=false` in its `gradle.properties`, for example the demo of the server, is
not in the BOM. The check `bomModules` fails if the BOM does not name exactly the published modules.

The coordinates are `io.github.savagematt:rego4k-bom:<version>`. `gradle.properties` holds the group and the version.
Nothing is in Maven Central yet. See "Publishing" in the [README](../../README.md#publishing) of the repository.

## Maven

Import the BOM in `dependencyManagement`, and then declare the modules without a version:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.savagematt</groupId>
      <artifactId>rego4k-bom</artifactId>
      <version>0.1.0-SNAPSHOT</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>io.github.savagematt</groupId>
    <artifactId>rego4k-core</artifactId>
  </dependency>
  <dependency>
    <groupId>io.github.savagematt</groupId>
    <artifactId>rego4k-builtins-stdlib-pure</artifactId>
  </dependency>
</dependencies>
```

## Gradle

Give the BOM to `platform`, and then declare the modules without a version:

```kotlin
dependencies {
    implementation(platform("io.github.savagematt:rego4k-bom:0.1.0-SNAPSHOT"))
    implementation("io.github.savagematt:rego4k-core")
    implementation("io.github.savagematt:rego4k-builtins-stdlib-pure")
}
```
