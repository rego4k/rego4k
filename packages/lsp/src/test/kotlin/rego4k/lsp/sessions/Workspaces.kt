package rego4k.lsp.sessions

/** A workspace of two modules in two packages, with each kind of name that the server resolves. */
object Workspaces {
    const val LIB = "file:///ws/lib.rego"
    const val APP = "file:///ws/app.rego"

    val lib = """
        package lib

        # METADATA
        # title: Admins
        # description: The names of the admins.
        admins contains name if {
            some user in input.users
            user.admin
            name := user.name
        }

        double(x) := y if {
            y := x * 2
        }

        grade(score) := "A" if {
            score >= 90
        } else := "B" if {
            score >= 80
        } else := "C"

        roles.reader := ["read"]
        roles.writer := ["read", "write"]
    """.trimIndent() + "\n"

    val app = """
        package app

        import data.lib as library
        import data.lib.roles as r

        default allow := false

        allow if {
            input.user in library.admins
        }

        allow if {
            count(r.writer) > library.double(1)
        }

        deny if not allow

        level := data.lib.grade(input.score)

        names := [n | some n in input.names; startswith(n, "a")]
        other := [n | n := "b"]

        shadow if {
            allow := 1
            allow == 1
        }
    """.trimIndent() + "\n"

    /** A session with the two modules open, after their diagnostics. */
    fun session(): LspSession = LspSession().also { session ->
        session.open(LIB, lib)
        session.open(APP, app)
        val diagnostics = session.diagnostics(LIB, APP)
        check(diagnostics.values.all { it.isEmpty() }) { "the workspace has errors: $diagnostics" }
    }
}
