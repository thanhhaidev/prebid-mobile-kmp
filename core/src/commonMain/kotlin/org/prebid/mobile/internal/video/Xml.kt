package org.prebid.mobile.internal.video

internal class XmlException(message: String) : Exception(message)

/** An element of a parsed XML document. [text] is its own character data (CDATA included), not its children's. */
internal class XmlElement(
    val name: String,
    val attributes: Map<String, String>,
    val children: List<XmlElement>,
    val text: String,
) {
    /** The name without a namespace prefix. */
    val localName: String get() = name.substringAfter(':')

    /** Trimmed text, which is how VAST URLs and values are read. */
    val value: String get() = text.trim()

    fun child(name: String): XmlElement? = children.firstOrNull { it.localName == name }

    fun children(name: String): List<XmlElement> = children.filter { it.localName == name }

    fun attr(name: String): String? =
        attributes[name] ?: attributes.entries.firstOrNull { it.key.substringAfter(':') == name }?.value
}

/**
 * A small, dependency-free XML parser for VAST: elements, attributes, text, CDATA and character / predefined
 * entities. Comments, processing instructions and the DOCTYPE are skipped. No validation, no external entities.
 */
internal object Xml {
    fun parse(input: String): XmlElement = XmlParser(input).document()
}

private class XmlParser(private val s: String) {
    private var i = 0

    fun document(): XmlElement {
        skipMisc()
        if (i >= s.length || s[i] != '<') throw XmlException("No root element")
        val root = element(depth = 0)
        skipMisc()
        if (i < s.length) throw XmlException("Content after the root element at $i")
        return root
    }

    /** Whitespace, comments, processing instructions and a DOCTYPE, before or after the root element. */
    private fun skipMisc() {
        while (true) {
            while (i < s.length && s[i].isWhitespace()) i++
            when {
                s.startsWith("<?", i) -> skipPast("?>")
                s.startsWith("<!--", i) -> skipPast("-->")
                s.startsWith("<!DOCTYPE", i) || s.startsWith("<!doctype", i) -> skipDoctype()
                else -> return
            }
        }
    }

    private fun skipPast(end: String) {
        val at = s.indexOf(end, i)
        if (at < 0) throw XmlException("Missing $end")
        i = at + end.length
    }

    private fun skipDoctype() {
        var brackets = 0
        while (i < s.length) {
            when (s[i]) {
                '[' -> brackets++
                ']' -> brackets--
                '>' -> if (brackets <= 0) { i++; return }
            }
            i++
        }
        throw XmlException("Unterminated DOCTYPE")
    }

    private fun element(depth: Int): XmlElement {
        if (depth > MAX_DEPTH) throw XmlException("Too deeply nested")
        expect('<')
        val name = name()
        val attributes = LinkedHashMap<String, String>()
        while (true) {
            skipWhitespace()
            if (i >= s.length) throw XmlException("Unterminated <$name>")
            if (s.startsWith("/>", i)) {
                i += 2
                return XmlElement(name, attributes, emptyList(), "")
            }
            if (s[i] == '>') {
                i++
                break
            }
            val key = name()
            skipWhitespace()
            expect('=')
            skipWhitespace()
            val quote = s.getOrNull(i)
            if (quote != '"' && quote != '\'') throw XmlException("Unquoted attribute $key")
            val end = s.indexOf(quote, i + 1)
            if (end < 0) throw XmlException("Unterminated attribute $key")
            attributes[key] = decodeEntities(s.substring(i + 1, end))
            i = end + 1
        }
        val children = ArrayList<XmlElement>()
        val text = StringBuilder()
        while (true) {
            if (i >= s.length) throw XmlException("Missing </$name>")
            when {
                s.startsWith("</", i) -> {
                    i += 2
                    val closing = name()
                    skipWhitespace()
                    expect('>')
                    if (closing != name) throw XmlException("</$closing> closes <$name>")
                    return XmlElement(name, attributes, children, text.toString())
                }
                s.startsWith("<![CDATA[", i) -> {
                    val end = s.indexOf("]]>", i)
                    if (end < 0) throw XmlException("Unterminated CDATA")
                    text.append(s, i + 9, end)
                    i = end + 3
                }
                s.startsWith("<!--", i) -> skipPast("-->")
                s.startsWith("<?", i) -> skipPast("?>")
                s[i] == '<' -> children += element(depth + 1)
                else -> {
                    val next = s.indexOf('<', i).let { if (it < 0) s.length else it }
                    text.append(decodeEntities(s.substring(i, next)))
                    i = next
                }
            }
        }
    }

    private fun name(): String {
        val start = i
        while (i < s.length && (s[i].isLetterOrDigit() || s[i] in "_:-.")) i++
        if (i == start) throw XmlException("Expected a name at $start")
        return s.substring(start, i)
    }

    private fun skipWhitespace() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    private fun expect(c: Char) {
        if (s.getOrNull(i) != c) throw XmlException("Expected '$c' at $i")
        i++
    }

    private companion object {
        const val MAX_DEPTH = 64
    }
}

/** `&lt;` `&gt;` `&amp;` `&quot;` `&apos;` and `&#NN;` / `&#xNN;`. Anything else is kept as written. */
internal fun decodeEntities(text: String): String {
    if ('&' !in text) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val end = if (c == '&') text.indexOf(';', i) else -1
        if (end < 0 || end - i > 10) {
            out.append(c)
            i++
            continue
        }
        val entity = text.substring(i + 1, end)
        val decoded: String? = when {
            entity == "lt" -> "<"
            entity == "gt" -> ">"
            entity == "amp" -> "&"
            entity == "quot" -> "\""
            entity == "apos" -> "'"
            entity.startsWith("#x") || entity.startsWith("#X") -> entity.substring(2).toIntOrNull(16)?.let(::codePoint)
            entity.startsWith("#") -> entity.substring(1).toIntOrNull()?.let(::codePoint)
            else -> null
        }
        if (decoded == null) {
            out.append(c)
            i++
        } else {
            out.append(decoded)
            i = end + 1
        }
    }
    return out.toString()
}

private fun codePoint(value: Int): String? = when {
    value < 0 || value > 0x10FFFF -> null
    value < 0x10000 -> value.toChar().toString()
    else -> {
        val v = value - 0x10000
        charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
    }
}
