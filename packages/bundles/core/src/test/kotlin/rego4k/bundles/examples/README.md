# Example bundles for the tests

- `bundle-dir/` is a bundle directory. It has a nested `data.json` and a `data.yaml`.
- `opa-build.tar.gz` is the output of OPA 1.23.0 for this directory: `opa build -b bundle-dir -o opa-build.tar.gz`.
  OPA merges the data into one `/data.json`, and it adds `rego_version` to the manifest.
