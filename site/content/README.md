# site/content

The website https://rego4k.dev: the home page, the pages of the reference, the guides, and the page of the format of
a signed decision (`/decision/v3`, the predicate type of a signed decision). A small Kotlin generator writes the pages
from Markdown with the design system. The site is a module of the repository, so that a test compiles and runs each
example of code that a page shows. The build does not publish the module.

## Build and preview the site

```sh
just site              # writes the site, and serves it on http://localhost:8000
just site 9000         # another port
./gradlew :site-content:site   # only writes the site to build/site
```

`just site` serves the directory with the file server of the JDK (`java -m jdk.httpserver`). The workflow
[`site`](../../.github/workflows/site.yml) runs `./gradlew :site-content:site` and publishes `build/site` to GitHub Pages. The
repository holds no generated HTML.

## The files

| Path | What it holds |
|---|---|
| `pages/` | The Markdown pages. `pages/guides/library.md` is the page `/guides/library/`, and `pages/docs/index.md` is the page `/docs/`. `Contents` (in `rego4k.site.pages`) gives their order in the navigation, and the sections of the sidebar of the docs. |
| `home/` | The prose of each band of the home page, one Markdown file for each band. The template of the home page (`HomePage`) holds the layout, the headings, the facts and the paths. |
| `VOICE.md` | The voice of the text on the pages, with examples. Read it before you write or change a page. |
| `design-system/` | The design system: `tokens.css`, `components.html` (the specimen), `DESIGN.md` (its rules and its change log), `assets/` (the logo and the favicon) and `fonts/` (JetBrains Mono). See `DESIGN.md`. |
| `src/main/kotlin` | The generator. |
| `src/test/kotlin` | The tests of the site, and the build files that the home page and the guides show (`BuildFilesTest`). |
| `../examples` | The complete programs of each page (`:site-examples`). The pages show parts of them. See its [README](../examples/README.md). |
| `../examples-spring-boot` | The Spring Boot application that mounts rego4k's http4k routes (`:site-examples-spring-boot`). See its [README](../examples-spring-boot/README.md). |

The generator copies `tokens.css`, `assets/` and `fonts/` of the design system, `site.css` (next to `Layout.kt`) and the
screenshots of the demo into the site, in `images/`. The task `screenshots` of the [demo](../../demo/README.md) takes them
with Playwright and Chromium on each build: `debugger-light.png` and `debugger-dark.png` are the debugger at a breakpoint, in the light and the dark colour scheme. A page shows the image of its theme. The task `site` gets them
from the configuration `screenshots` of the demo. Without Chromium, the demo takes no screenshot, and the site has no
image there. The tests write the site with a grey placeholder for each screenshot (`PlaceholderScreenshots`).

## The concepts

- **Page**: a Markdown file of `pages/`, with one `#` heading, its title. The first paragraph is the description of the
  page. The layout puts the navigation, the list of the pages and the footer around it.
- **Example**: lines of a source between `// example <name>` and `// example end` (`#` in Rego). The source is a
  program or a test of [`site/examples`](../examples/README.md), or a build file in `BuildFilesTest`. A Markdown page
  shows an example with a fenced block that names it, and holds no code itself:
  ````markdown
  ```kotlin library-compile
  ```
  ````
- **Code block**: a fenced block of a page. A `kotlin` block, a `java` block, a `rego` block and a `gradle` block (a
  build file) must name an example, or the generator stops. A block of another language, for example `sh`, `json` or
  `text`, can hold its own text.
- **Module facts**: the Maven coordinates, the dependencies and the README of a module on the page `/docs/modules/`.
  The generator reads them from the build files each time that it writes the site (`rego4k.site.modules`):
  `settings.gradle.kts` and the plugin `published` give the names, `build.gradle.kts` gives the `api` and
  `implementation` dependencies, and `gradle/libs.versions.toml` gives the coordinates of a library. The Markdown
  holds the prose of each module, and the line `<!-- module facts -->` in its section shows where the facts go. The
  reader of a build file knows only the forms of a dependency that rego4k uses. It stops on a line that it cannot read,
  so that no dependency goes missing.
- **Link**: a link that starts with `/` goes to a page of the site. A link to a path of the repository, for example
  `modules/core/README.md`, goes to the file on GitHub. Each module keeps its README in the repository, and the site
  links to it.

## How the examples are tested

The code of an example is in a program or a test of `site/examples`, so the Kotlin compiler compiles it, and a test
runs it and examines the result. A page shows parts of a complete program, and links to their lines on GitHub.
We chose this over a Markdown file that holds the code and a test that extracts and compiles it: that needs the Kotlin
compiler or a script engine in the tests, and the code in the Markdown has no IDE. With the code in the tests, a
refactor of the API changes the examples too, and a page cannot show code that does not compile.

`SiteTest` checks the site that the generator writes:
- Each page has one `h1`.
- Each image has `alt` text.
- Each link in the site goes to a page or a file of the site, and to an `id` of the page.
- Each link to a file of the repository names a file or a directory that exists.
- A page loads nothing from another host, except the fonts of Fontshare (see `DESIGN.md`).
- The family names of the tokens are the names of the fonts.
- Each example is on a page, so no example is dead code.
- The link under each example goes to the lines of its file that hold its code.
- Each block of code of each page, the home page included, is a part of a program or a test of `site/examples`.
  This is the allow-list of the exceptions:
  - A block of `sh`, `json` or `text` can hold its own text: a command line, a JSON document or plain text.
  - A build file (`gradle`) is an example of `BuildFilesTest` in this module.

`ContrastTest` checks the contrast of each pair of colour tokens that the site puts one on the other, in both themes:
4.5:1 for text and 3:1 for a graphic.

`BrowserTest` loads each page in a headless browser (the WebKit engine of JavaFX, `Browser` in the test fixtures of
`rego4k-server-debugger`), at 390, 768 and 1440 px wide, in the light and the dark theme. On each page, at each width:
- the page does not scroll sideways, and no element goes past the right edge, except in a box that scrolls (a block of
  code or a table);
- each image loads, and the console has no messages;
- on the home page at 1440 x 900, the main button of the hero is in the first screen. This check runs only when the
  fonts of Fontshare load, because the height of the headline depends on its font.

Run `./gradlew :site-content:shots` to run `BrowserTest` and also save a screenshot of the full page for each page, width and
theme in `.scratch/site-shots/` (`<page>-<width>-<theme>.png`). Look at them before the site goes out. Where a
firewall blocks Fontshare, the screenshots show the fallback fonts of the tokens.

A `gradle` example is in a test that checks that each artifact `dev.rego4k:rego4k-*` that it names is a module of the
repository (`Artifacts`).

## Why it is a separate module

The site is not a part of the library: nobody depends on it, and the build does not publish it. It is below `site`
at the top of the repository, next to `modules` and `demo`, for the same reason as the demo. The programs that its pages show are in
`site/examples`, so that the generator needs only `rego4k-core`.

## Dependencies

- [`rego4k-core`](../../modules/core/README.md), for the tokens of Rego (`RegoTokens`) that colour the Rego code.
- [commonmark-java](https://github.com/commonmark/commonmark-java) with its extensions for tables and heading anchors:
  the Markdown parser and HTML renderer. It has no other dependencies.
- [kotlinx.html](https://github.com/Kotlin/kotlinx.html): the templates of the pages.
- The tests depend on the test fixtures of `rego4k-server-debugger`, for its headless browser (`Browser`).
