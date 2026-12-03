package rego4k.demo.directories

/** A directory of bundles does not have the layout of the demo, or the demo cannot write a file in it. The [message] names the path. */
class DirectoryException(message: String) : Exception(message)
