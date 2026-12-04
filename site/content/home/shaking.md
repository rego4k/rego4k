Teams share a **`lib` directory** of Rego, and each service bundles all of it. A change to any shared rule then changes the **hash** of each bundle.

`Bundle.shake` follows the references from each **entrypoint** and keeps only the rules and the data that they reach. The hash of the bundle then changes only when an entrypoint can behave differently. The shake also lists the **builtins** that the kept rules call.
