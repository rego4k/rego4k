package rego4k.compilation

/**
 * The result of a compile: the rules of all the modules, in a tree that has the shape of the data document.
 * For example, the rule `allow` in `package authz` is at `root.children["authz"].children["allow"]`.
 */
class CompiledPolicy(val root: RuleNode)
