# bundles

OPA bundles: the policy and the data of one deployment, as a `.tar.gz` file or a directory.
- [`core`](core/README.md): read and write a bundle, tree shaking (`Bundle.shake`), and the hash of a bundle. It has
  no cryptography.
- [`signing`](signing/README.md): verify and sign a bundle, with the same format and the same options as OPA. It is a
  separate module, so that an application that does not sign bundles does not get the signing code.
