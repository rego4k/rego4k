package rego4k.site

import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

/**
 * The screenshots for the tests of the site. The task `screenshots` of the demo takes the real screenshots with
 * Playwright, and the task `site` copies them. The tests do not start a browser of Playwright, so they write the site
 * with a grey image of the same name and size in place of each screenshot.
 */
object PlaceholderScreenshots {
    /** The name of each screenshot that a page shows, with its width and height. */
    private val sizes = mapOf("debugger.png" to (1400 to 900))

    /** A directory with a placeholder image for each screenshot. */
    val directory: File = Files.createTempDirectory("screenshots").toFile().also { dir ->
        for ((name, size) in sizes) {
            val image = BufferedImage(size.first, size.second, BufferedImage.TYPE_INT_RGB)
            image.createGraphics().apply { color = java.awt.Color.LIGHT_GRAY; fillRect(0, 0, size.first, size.second); dispose() }
            ImageIO.write(image, "png", dir.resolve(name))
        }
    }
}
