package rego4k.fuzz

import rego4k.fuzz.generation.Program

/** One case to run. If the case comes from a generated [Program], the shrinker can make it smaller. */
data class Item(val case: FuzzCase, val program: Program?) {
    /** The length of the text of the case. The report shrinks and shows the smallest cases first. */
    val size get() = case.modules.sumOf { it.length } + case.query.length
}
