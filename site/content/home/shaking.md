It's common for teams to have a library of Rego files containing shared utility rules.

Often all the rules are added to every bundle. But sometimes we want to use the bundle in a context that will only ever
care about one or two entrypoints. That leaves a lot of extra code in the bundle that users don't care about but have
to read around to understand the rules they care about.

There are also some situations where publishing a new version of a Rego bundle triggers downstream re-computations of 
decisions based on the old version. If the bundle has only changed version as a result of code that could never have 
been reached by the previous decisions, this is a waste.

`Bundle.shake` accepts a bundle and a list of entrypoints and keeps only the rules and the data that are needed to
support those entrypoints. 

The hash/version of the shaken bundle only changes when it really could produce a different decision. And the source code 
in the shaken bundle is much easier for users to read and understand, because there's less of it. 