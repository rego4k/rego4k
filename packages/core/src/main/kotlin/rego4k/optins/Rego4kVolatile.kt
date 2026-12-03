package rego4k.optins

/**
 * Marks a declaration that is volatile. A volatile declaration can change in any release, also in a patch release.
 * It is not part of the stable API of rego4k. Internal components, for example the `TypeChecker`, are volatile.
 *
 * You can use a volatile declaration if you need it. Then you must opt in with `@OptIn(Rego4kVolatile::class)`, so that
 * you know that you depend on it. When you update rego4k, examine each use again.
 */
@RequiresOptIn(message = "This declaration of rego4k is volatile. It can change in any release.", level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.CONSTRUCTOR, AnnotationTarget.TYPEALIAS)
annotation class Rego4kVolatile
