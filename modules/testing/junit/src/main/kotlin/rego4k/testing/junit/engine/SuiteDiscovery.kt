package rego4k.testing.junit.engine

import org.junit.platform.commons.support.ReflectionSupport
import org.junit.platform.engine.EngineDiscoveryRequest
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.UniqueId
import org.junit.platform.engine.discovery.ClassSelector
import org.junit.platform.engine.discovery.ClasspathRootSelector
import org.junit.platform.engine.discovery.PackageSelector
import org.junit.platform.engine.discovery.UniqueIdSelector
import org.junit.platform.engine.support.descriptor.EngineDescriptor
import rego4k.ast.terms.text
import rego4k.testing.RegoTestRunner
import rego4k.testing.junit.RegoTestSuite
import rego4k.testing.rules.TestRules
import java.lang.reflect.Modifier

/** Discovers public concrete [RegoTestSuite] classes and parses their modules into JUnit descriptors. */
object SuiteDiscovery {
    /** Builds the descriptor tree under [engineId] for all suites that match [request]. */
    fun discover(request: EngineDiscoveryRequest, engineId: UniqueId): TestDescriptor {
        val root = EngineDescriptor(engineId, "Rego")
        val selectedIds = request.getSelectorsByType(UniqueIdSelector::class.java).map { it.uniqueId }
        val broad = request.hasBroadSelector()
        for (suiteClass in suiteClasses(request, engineId)) {
            val suite = discoverSuite(engineId, suiteClass)
            if (!broad && selectedIds.isNotEmpty()) prune(suite, selectedIds)
            if (suite.children.isNotEmpty() || suite.error != null && (broad || selectedIds.matches(suite.uniqueId))) {
                root.addChild(suite)
            }
        }
        return root
    }

    @Suppress("UNCHECKED_CAST")
    private fun suiteClasses(request: EngineDiscoveryRequest, engineId: UniqueId): List<Class<out RegoTestSuite>> = buildSet {
        request.getSelectorsByType(ClassSelector::class.java).map { it.javaClass }.filterTo(this, ::isSuiteClass)
        request.getSelectorsByType(PackageSelector::class.java).forEach {
            addAll(ReflectionSupport.findAllClassesInPackage(it.packageName, ::isSuiteClass) { true })
        }
        request.getSelectorsByType(ClasspathRootSelector::class.java).forEach {
            addAll(ReflectionSupport.findAllClassesInClasspathRoot(it.classpathRoot, ::isSuiteClass) { true })
        }
        request.getSelectorsByType(UniqueIdSelector::class.java).map { it.uniqueId }.filter { it.hasPrefix(engineId) }.forEach { id ->
            val name = id.segments.firstOrNull { it.type == "suite" }?.value ?: return@forEach
            ReflectionSupport.tryToLoadClass(name).toOptional().orElse(null)?.takeIf(::isSuiteClass)?.let(::add)
        }
    }.map { it as Class<out RegoTestSuite> }.sortedBy { it.name }

    private fun discoverSuite(engineId: UniqueId, suiteClass: Class<out RegoTestSuite>): SuiteDescriptor {
        val suiteId = engineId.append("suite", suiteClass.name)
        val (suite, rules) = try {
            val s = instantiate(suiteClass)
            if (s.bundle.manifest != null) s.bundle.parse(s.rego)
            val runner = RegoTestRunner(s.rego, s.filter, s.strictBuiltinErrors, s.traced, s.parallel)
            s to TestRules(runner.parse(s.bundle.modules))
        } catch (e: Throwable) {
            return SuiteDescriptor(suiteId, suiteClass, error = e)
        }
        val descriptor = SuiteDescriptor(suiteId, suiteClass, suite, rules)
        val tests = rules.tests.filter { suite.filter == null || suite.filter!!.containsMatchIn(it.document.text()) }
        for ((pkg, pkgTests) in tests.groupBy { it.pkg.text() }) {
            val pkgDescriptor = PackageDescriptor(suiteId.append("package", pkg), pkg, pkgTests.first().rule.location)
            pkgTests.forEach { pkgDescriptor.addChild(RuleDescriptor(pkgDescriptor.uniqueId.append("rule", it.name), it)) }
            descriptor.addChild(pkgDescriptor)
        }
        return descriptor
    }

    private fun prune(suite: SuiteDescriptor, selected: List<UniqueId>) {
        if (selected.any { suite.uniqueId.hasPrefix(it) }) return
        for (pkg in suite.children.toList()) {
            if (selected.any { pkg.uniqueId.hasPrefix(it) }) continue
            pkg.children.toList().filterNot { selected.matches(it.uniqueId) }.forEach(pkg::removeChild)
            if (pkg.children.isEmpty()) suite.removeChild(pkg)
        }
    }

    private fun instantiate(clazz: Class<out RegoTestSuite>): RegoTestSuite {
        val instance = clazz.declaredFields.firstOrNull { it.name == "INSTANCE" && Modifier.isStatic(it.modifiers) }
        return if (instance != null) instance.apply { isAccessible = true }.get(null) as RegoTestSuite
        else clazz.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    }

    private fun isSuiteClass(clazz: Class<*>): Boolean =
        RegoTestSuite::class.java.isAssignableFrom(clazz) &&
            Modifier.isPublic(clazz.modifiers) &&
            !clazz.isInterface &&
            !Modifier.isAbstract(clazz.modifiers) &&
            !clazz.isLocalClass &&
            !clazz.isAnonymousClass &&
            (clazz.enclosingClass == null || Modifier.isStatic(clazz.modifiers))

    private fun EngineDiscoveryRequest.hasBroadSelector() =
        getSelectorsByType(ClassSelector::class.java).isNotEmpty() ||
            getSelectorsByType(PackageSelector::class.java).isNotEmpty() ||
            getSelectorsByType(ClasspathRootSelector::class.java).isNotEmpty()

    private fun List<UniqueId>.matches(id: UniqueId) = isEmpty() || any { id.hasPrefix(it) || it.hasPrefix(id) }
}
