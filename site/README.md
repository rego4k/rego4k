# site

The website https://rego4k.dev, in one module:
- [`content`](content/README.md) (`:site-content`): the pages, the design system, the generator and the tests of
  the site. `just site` writes the site and serves it.

The site is not a part of the library: nobody depends on it, and the build does not publish it.
