# site

The website https://rego4k.dev, in two modules:
- [`content`](content/README.md) (`:site-content`): the pages, the design system, the generator and the tests of
  the site. `just site` writes the site and serves it.
- [`examples`](examples/README.md) (`:site-examples`): the complete programs of the guides and of the docs. The pages
  show parts of them, and their tests run them.

The site is not a part of the library: nobody depends on it, and the build does not publish it.
