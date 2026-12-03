package rego4k.builtins.contexts

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ZoneDataTest {
    @Test
    fun `the version is the name of a release of the tz database, for example 2026e`() {
        assertTrue(ZoneData.version.matches(Regex("""\d{4}[a-z]+""")), ZoneData.version)
    }
}
