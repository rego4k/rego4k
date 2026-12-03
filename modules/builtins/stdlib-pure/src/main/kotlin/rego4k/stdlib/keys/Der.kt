package rego4k.stdlib.keys

import rego4k.optins.Rego4kVolatile

/** A minimal DER reader. */
@Rego4kVolatile object Der {
    class Node(val tag: Int, val content: ByteArray, val children: List<Node>)

    fun parse(b: ByteArray): Node = read(b, 0).first

    private fun read(b: ByteArray, start: Int): Pair<Node, Int> {
        var i = start
        val tag = b[i++].toInt() and 0xff
        var len = b[i++].toInt() and 0xff
        if (len and 0x80 != 0) {
            val n = len and 0x7f
            len = 0
            repeat(n) { len = (len shl 8) or (b[i++].toInt() and 0xff) }
        }
        val content = b.copyOfRange(i, i + len)
        val constructed = tag and 0x20 != 0
        val children = ArrayList<Node>()
        if (constructed) {
            var j = 0
            while (j < content.size) { val (c, next) = read(content, j); children += c; j = next }
        }
        return Node(tag, content, children) to i + len
    }
}
