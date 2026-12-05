# query: data.example.rule
package example

rule contains message if {
	strings := {i | input[i]}
	strings & set() != strings
	message := sprintf("%v", [strings])
}
