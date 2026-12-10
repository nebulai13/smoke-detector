package org.smokedetector.screens.testing

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// Reading the words of the app (:app's strings.xml) and of the web client (web/src/i18n/*.ts) for the strings tests.
// The build passes both folders as system properties (screens/build.gradle.kts).

/** The words of one `strings.xml`: `<string>` by name, `<plurals>` by name and quantity. Unescaped as aapt does. */
class AndroidStrings(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>) {
    companion object {
        private val resources = File(System.getProperty("smokedetector.appResources") ?: error("No smokedetector.appResources"))

        /** `values` for English, `values-de` for German. */
        fun of(language: String): AndroidStrings =
            read(File(resources, (if (language == "en") "values" else "values-$language") + "/strings.xml"))

        fun read(file: File): AndroidStrings {
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val strings = linkedMapOf<String, String>()
            val plurals = linkedMapOf<String, Map<String, String>>()
            val stringNodes = document.getElementsByTagName("string")
            for (index in 0 until stringNodes.length) {
                val element = stringNodes.item(index) as Element
                check(strings.put(element.getAttribute("name"), unescape(element.textContent)) == null) { "Twice: ${element.getAttribute("name")} in $file" }
            }
            val pluralNodes = document.getElementsByTagName("plurals")
            for (index in 0 until pluralNodes.length) {
                val element = pluralNodes.item(index) as Element
                val items = element.getElementsByTagName("item")
                plurals[element.getAttribute("name")] = (0 until items.length).associate { item ->
                    val node = items.item(item) as Element
                    node.getAttribute("quantity") to unescape(node.textContent)
                }
            }

            return AndroidStrings(strings, plurals)
        }

        /** What aapt makes of a resource text: quotes and backslash escapes removed. */
        fun unescape(raw: String): String {
            val quoted = raw.length >= 2 && raw.startsWith('"') && raw.endsWith('"')
            val text = if (quoted) raw.substring(1, raw.length - 1) else raw
            val out = StringBuilder()
            var index = 0
            while (index < text.length) {
                val char = text[index]
                if (char == '\\' && index + 1 < text.length) {
                    val next = text[index + 1]
                    out.append(
                        when (next) {
                            'n' -> '\n'
                            't' -> '\t'
                            else -> next
                        },
                    )
                    index += 2
                } else {
                    check(char != '\'' || quoted) { "An apostrophe that aapt refuses: $raw" }
                    check(char != '"') { "A double quote that aapt drops: $raw" }
                    out.append(char)
                    index += 1
                }
            }

            return out.toString()
        }
    }
}

/** The texts of a web language file, by their dotted key (`login.title`, `problem.rateLimited_one`). */
object WebTexts {
    private val folder = File(System.getProperty("smokedetector.webTexts") ?: error("No smokedetector.webTexts"))

    fun of(language: String): Map<String, String> = parse(File(folder, "$language.ts").readText())

    /** Reads the object literal of `export const xx… = { … }`: keys, nested objects and single-quoted strings. */
    fun parse(source: String): Map<String, String> {
        val texts = linkedMapOf<String, String>()
        var at = source.indexOf("= {", source.indexOf("export const")) + 2

        fun skip() {
            while (at < source.length) {
                when {
                    source[at].isWhitespace() -> at += 1
                    source.startsWith("//", at) -> at = source.indexOf('\n', at)
                    source.startsWith("/*", at) -> at = source.indexOf("*/", at) + 2
                    else -> return
                }
            }
        }

        fun string(): String {
            val quote = source[at++]
            val out = StringBuilder()
            while (source[at] != quote) {
                if (source[at] == '\\') {
                    at += 1
                    out.append(if (source[at] == 'n') '\n' else source[at])
                } else {
                    out.append(source[at])
                }
                at += 1
            }
            at += 1

            return out.toString()
        }

        fun obj(prefix: String) {
            check(source[at] == '{') { "Expected { at $at" }
            at += 1
            while (true) {
                skip()
                if (source[at] == '}') {
                    at += 1
                    return
                }
                val key = if (source[at] == '\'' || source[at] == '"') {
                    string()
                } else {
                    Regex("[A-Za-z_$][\\w$]*").matchAt(source, at)!!.value.also { at += it.length }
                }
                skip()
                check(source[at] == ':') { "Expected : after $prefix$key" }
                at += 1
                skip()
                if (source[at] == '{') obj("$prefix$key.") else texts["$prefix$key"] = string()
                skip()
                if (source[at] == ',') at += 1
            }
        }

        obj("")

        return texts
    }

    /**
     * The web's words with its placeholders (`{{name}}`, `{{name, number}}`) written as Android's: the n-th name that
     * appears becomes `%n$s` or `%n$d` by [kinds] (`d` for a number). A literal `%` becomes `%%` when there are
     * placeholders (a formatted resource).
     */
    fun asAndroid(web: String, kinds: List<Char>): String {
        val names = mutableListOf<String>()
        val escaped = if (kinds.isEmpty()) web else web.replace("%", "%%")

        return Regex("\\{\\{([^}]+)}}").replace(escaped) { match ->
            val name = match.groupValues[1].substringBefore(',').trim()
            if (name !in names) names += name
            val index = names.indexOf(name)
            "%${index + 1}\$${kinds.getOrElse(index) { '?' }}"
        }
    }
}

/** The placeholders of an Android text in order of their numbers, e.g. `[s, d]`; fails on a `%` that is neither. */
fun placeholdersOf(text: String): List<Char> {
    val found = sortedMapOf<Int, Char>()
    var index = 0
    while (index < text.length) {
        if (text[index] == '%') {
            if (text.startsWith("%%", index)) {
                index += 2
                continue
            }
            val match = Regex("%(\\d+)\\$([sd])").matchAt(text, index) ?: error("A % that is no placeholder: $text")
            val number = match.groupValues[1].toInt()
            found[number] = match.groupValues[2][0]
            index += match.value.length
        } else {
            index += 1
        }
    }
    check(found.keys.toList() == (1..found.size).toList()) { "Placeholders not numbered 1, 2, …: $text" }

    return found.values.toList()
}
