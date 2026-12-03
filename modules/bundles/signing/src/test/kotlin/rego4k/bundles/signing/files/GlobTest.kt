package rego4k.bundles.signing.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class GlobTest {
    /**
     * The table of `match_test.go` in Go's `path/filepath`. A bad pattern (`ErrBadPattern` in Go) matches no path,
     * because OPA's `isFileExcluded` ignores the error. The last rows are not in Go's table: they examine runes
     * that a character class or a `*` can cut, and a class that matches `/`.
     */
    @ParameterizedTest
    @CsvSource(
        delimiter = '|', quoteCharacter = '"',
        textBlock = """
        abc            | abc                  | true
        *              | abc                  | true
        *c             | abc                  | true
        a*             | a                    | true
        a*             | abc                  | true
        a*             | ab/c                 | false
        a*/b           | abc/b                | true
        a*/b           | a/c/b                | false
        a*b*c*d*e*/f   | axbxcxdxe/f          | true
        a*b*c*d*e*/f   | axbxcxdxexxx/f       | true
        a*b*c*d*e*/f   | axbxcxdxe/xxx/f      | false
        a*b*c*d*e*/f   | axbxcxdxexxx/fff     | false
        a*b?c*x        | abxbbxdbxebxczzx     | true
        a*b?c*x        | abxbbxdbxebxczzy     | false
        ab[c]          | abc                  | true
        ab[b-d]        | abc                  | true
        ab[e-g]        | abc                  | false
        ab[^c]         | abc                  | false
        ab[^b-d]       | abc                  | false
        ab[^e-g]       | abc                  | true
        a\*b           | a*b                  | true
        a\*b           | ab                   | false
        a?b            | a☺b                  | true
        a[^a]b         | a☺b                  | true
        a???b          | a☺b                  | false
        a[^a][^a][^a]b | a☺b                  | false
        [a-ζ]*         | α                    | true
        *[a-ζ]         | A                    | false
        a?b            | a/b                  | false
        a*b            | a/b                  | false
        [\]a]          | ]                    | true
        [\-]           | -                    | true
        [x\-]          | x                    | true
        [x\-]          | -                    | true
        [x\-]          | z                    | false
        [\-x]          | x                    | true
        [\-x]          | -                    | true
        [\-x]          | a                    | false
        []a]           | ]                    | false
        [-]            | -                    | false
        [x-]           | x                    | false
        [x-]           | -                    | false
        [x-]           | z                    | false
        [-x]           | x                    | false
        [-x]           | -                    | false
        [-x]           | a                    | false
        \              | a                    | false
        [a-b-c]        | a                    | false
        [              | a                    | false
        [^             | a                    | false
        [^bc           | a                    | false
        a[             | a                    | false
        a[             | ab                   | false
        a[             | x                    | false
        a/b[           | x                    | false
        *x             | xxx                  | true
        [a-]*          | -x                   | false
        [              | [                    | false
        *[             | x                    | false
        a[/]b          | a/b                  | true
        a[^x]b         | a/b                  | true
        ?.wasm         | 😀.wasm               | true
        ??.wasm        | 😀.wasm               | false
        *[�]           | é                    | true""",
    )
    fun `matches as Go's filepath Match`(pattern: String, path: String, matches: Boolean) {
        assertEquals(matches, Glob(pattern).matches(path))
    }
}
