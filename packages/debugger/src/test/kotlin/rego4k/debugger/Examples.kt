package rego4k.debugger

// The policy and the documents of the tests of the debugger. The page has the same example.

internal val POLICY = """
    package app

    default allow := false

    allow if {
    	some role in input.user.roles
    	role in data.admins
    }

    deny contains msg if {
    	some item in input.items
    	item.price > 100
    	msg := sprintf("item %s costs too much", [item.id])
    }
""".trimIndent()

internal const val INPUT = """{"user": {"roles": ["dev", "admin"]}, "items": [{"id": "a", "price": 5}, {"id": "b", "price": 500}]}"""
internal const val DATA = """{"admins": ["admin"]}"""
