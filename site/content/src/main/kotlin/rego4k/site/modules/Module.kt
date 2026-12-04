package rego4k.site.modules

/**
 * A published module of rego4k: its [directory] from the root of the repository (for example `modules/builtins/re2`),
 * its Maven [group] and [artifactId] (`rego4k-builtins-re2`), and the [dependencies] of its main source set. A
 * [platform][isPlatform] (the BOM) has no dependencies: it names the version of each other module.
 */
class Module(val directory: String, val group: String, val artifactId: String, val isPlatform: Boolean, val dependencies: List<Dependency>)
