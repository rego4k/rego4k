package rego4k.debugger.catalogs

/** A [WritableCatalog] did not save the files. The page shows the [message], for example the file that changed on disk. */
class SaveException(message: String) : Exception(message)
