// The commands that sign and verify decisions and inputs. `rego4k-cli-full` puts them in the `rego4k` jar. See the README.

plugins { id("library") }

dependencies {
    api(project(":cli-core"))
    api(project(":signing-signer"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
}
