package rego4k.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.pow

/**
 * The contrast of each pair of colour tokens that the site puts one on the other, in the light and the dark theme of
 * `design-system/tokens.css`. Text needs 4.5:1 (WCAG 2.2, level AA). A graphic, such as the check of the mark, needs 3:1.
 */
class ContrastTest {
    private val tokens = File("design-system/tokens.css").readText()

    /** The colour tokens of a theme: the light theme is the first `:root` block, the dark theme is `[data-theme="dark"]`. */
    private val themes = mapOf(
        "light" to colours(tokens.substringBefore("@media")),
        "dark" to colours(tokens.substringAfter(":root[data-theme=\"dark\"]")),
    )

    @Test
    fun `each pair of colours has enough contrast in each theme`() {
        val failures = themes.flatMap { (theme, colour) ->
            PAIRS.mapNotNull { (foreground, background, minimum) ->
                val ratio = contrast(colour.getValue(foreground), colour.getValue(background))
                if (ratio < minimum) "$theme: $foreground on $background is %.2f:1, less than %.1f:1".format(ratio, minimum) else null
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /** The dark theme is in two blocks: one for `prefers-color-scheme: dark`, and one for the attribute `data-theme`. */
    @Test
    fun `the two blocks of the dark theme have the same colours`() {
        assertEquals(themes.getValue("dark"), colours(tokens.substringAfter("@media").substringBefore(":root[data-theme=\"dark\"]")))
    }

    private fun colours(css: String) = Regex("""--(color-[\w-]+):\s*#([0-9a-fA-F]{6})""").findAll(css).associate { it.groupValues[1] to it.groupValues[2] }

    /** The contrast ratio of two colours `rrggbb`, from their relative luminance. */
    private fun contrast(a: String, b: String): Double {
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun luminance(hex: String): Double {
        val (r, g, b) = (0..2).map { hex.substring(2 * it, 2 * it + 2).toInt(16) / 255.0 }.map { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private companion object {
        const val TEXT = 4.5
        const val GRAPHIC = 3.0

        /** The foreground, the background and the minimum contrast of each pair that `site.css` uses. */
        val PAIRS = listOf(
            Triple("color-text", "color-bg", TEXT),
            Triple("color-text", "color-surface", TEXT),
            Triple("color-text", "color-accent-soft", TEXT),
            Triple("color-muted", "color-bg", TEXT),
            Triple("color-muted", "color-surface", TEXT),
            Triple("color-accent", "color-bg", TEXT),
            Triple("color-accent", "color-surface", TEXT),
            Triple("color-accent", "color-accent-soft", TEXT),
            Triple("color-accent-text", "color-accent", TEXT),
            Triple("color-highlight-text", "color-highlight", TEXT),
            Triple("color-block-text", "color-block", TEXT),
            Triple("color-block-muted", "color-block", TEXT),
            Triple("color-code-keyword", "color-block", TEXT),
            Triple("color-code-string", "color-block", TEXT),
            Triple("color-text", "color-code-inline", TEXT),
            Triple("color-accent", "color-code-inline", TEXT),
            Triple("color-muted", "color-code-inline", TEXT),
            Triple("color-highlight-ink", "color-bg", GRAPHIC),
            Triple("color-highlight-ink", "color-surface", GRAPHIC),
        )
    }
}
