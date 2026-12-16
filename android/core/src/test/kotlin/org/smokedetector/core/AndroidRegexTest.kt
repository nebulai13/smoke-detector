package org.smokedetector.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Android compiles regular expressions with ICU, not with the JDK's engine. ICU refuses a closing `}` that closes
 * nothing and is not escaped (`PatternSyntaxException`); the JDK takes it as the character. The app died of such a
 * pattern at its first start on an emulator while every test on the JVM passed, so the patterns are read here as text.
 */
class AndroidRegexTest {
    @Test
    fun `NFR-03 no pattern of the core has a closing brace that Android refuses`() {
        val patterns = File("src/main").walk().filter { it.extension == "kt" }
            .flatMap { file -> LITERAL.findAll(file.readText()).map { file.name to patternOf(it) } }.toList()

        assertTrue(patterns.isNotEmpty(), "no pattern was found: does this test still read the sources?")
        assertEquals(emptyList<Pair<String, String>>(), patterns.filter { (_, pattern) -> hasBareClosingBrace(pattern) })
    }

    @Test
    fun `the check knows a bare closing brace from an escaped one, a quantifier, a property and a class`() {
        assertTrue(hasBareClosingBrace("""\{([^}/]+)}"""))
        assertEquals(false, hasBareClosingBrace("""\{([^}/]+)\}"""))
        assertEquals(false, hasBareClosingBrace("""^\d{4}-\p{Pd}[}]$"""))
    }

    private fun patternOf(match: MatchResult): String =
        match.groupValues[1].ifEmpty { match.groupValues[2].replace("\\\\", "\\").replace("\\\"", "\"") }

    private fun hasBareClosingBrace(pattern: String): Boolean {
        var inClass = false
        var open = 0
        var at = 0
        while (at < pattern.length) {
            when (pattern[at]) {
                '\\' -> {
                    // An escaped character, or \p{…}, \P{…}, \x{…}, whose brace is opened right after the letter.
                    at++
                    if (pattern.getOrNull(at) in setOf('p', 'P', 'x') && pattern.getOrNull(at + 1) == '{') {
                        at = pattern.indexOf('}', at)
                        if (at < 0) return false
                    }
                }
                '[' -> inClass = true
                ']' -> inClass = false
                '{' -> if (!inClass) open++
                '}' -> if (!inClass && --open < 0) return true
            }
            at++
        }
        return false
    }

    private companion object {
        /** `Regex("…")` and `Regex("""…""")`. */
        val LITERAL = Regex("Regex\\((?:\"\"\"(.*?)\"\"\"|\"((?:\\\\.|[^\"\\\\])*)\")")
    }
}
