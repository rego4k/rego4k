package rego4k.yaml.golang

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.optins.Rego4kVolatile

/** The tests of [isPrint]. */
@OptIn(Rego4kVolatile::class)
class GoSyntaxTest {
    @Test
    fun `letters, symbols and the ASCII space are printable`() {
        assertTrue(isPrint('a'.code))
        assertTrue(isPrint('€'.code))
        assertTrue(isPrint(' '.code))
    }

    @Test
    fun `control characters and other spaces are not printable`() {
        assertFalse(isPrint('\n'.code))
        assertFalse(isPrint(0x00a0))
        assertFalse(isPrint(0xe000))
    }
}
