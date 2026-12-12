package com.eevdf.capabilities.designsystem.screens

/** A mistake in a screen file: where ([line], 1-based) and what. */
class YamlException(val line: Int, message: String) : Exception("line $line: $message")

/**
 * A small reader for the part of YAML that screen files use. No library, no reflection, plain JVM, so the same code runs
 * in the app and in the unit tests that check every screen file.
 *
 * Supported: block mappings and sequences (spaces only, no tabs); inline `{a: 1, b: [x, y]}` and `[a, b]`; plain,
 * 'single' and "double" quoted text; `|` and `>` block text (with `-` to drop the final newline); `#` comments;
 * `true` / `false` / `null` / whole numbers / decimals. Not supported, and rejected rather than guessed at: anchors,
 * tags, multi-document files, complex keys.
 *
 * Results: maps are `Map<String, Any?>` (in file order), lists `List<Any?>`, numbers `Long` / `Double`.
 */
object Yaml {

    fun parse(text: String): Any? = Reader(text).document()

    private class Line(val no: Int, var indent: Int, var text: String, val raw: String)

    private class Reader(source: String) {
        private val lines: List<Line>
        private var pos = 0

        init {
            lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n').mapIndexed { i, raw ->
                var indent = 0
                while (indent < raw.length && raw[indent] == ' ') indent++
                val content = stripComment(raw.substring(indent)).trimEnd()
                if (content.isNotEmpty() && indent < raw.length && raw[indent] == '\t') {
                    throw YamlException(i + 1, "tabs are not allowed for indentation; use spaces")
                }
                Line(i + 1, indent, content, raw)
            }
        }

        fun document(): Any? {
            skipBlank()
            if (pos >= lines.size) return null
            val value = block(lines[pos].indent)
            skipBlank()
            if (pos < lines.size) fail(lines[pos], "unexpected content (check the indentation)")
            return value
        }

        private fun fail(line: Line, message: String): Nothing = throw YamlException(line.no, message)

        private fun skipBlank() { while (pos < lines.size && lines[pos].text.isEmpty()) pos++ }

        private fun isSeqItem(text: String) = text == "-" || text.startsWith("- ")

        private fun block(indent: Int): Any? {
            val l = lines[pos]
            return when {
                isSeqItem(l.text) -> sequence(indent)
                splitKey(l.text) != null -> mapping(indent)
                else -> { pos++; scalarOrFlow(l.text, l) }
            }
        }

        private fun sequence(indent: Int): List<Any?> {
            val out = ArrayList<Any?>()
            while (true) {
                skipBlank()
                if (pos >= lines.size) break
                val l = lines[pos]
                if (l.indent < indent) break
                if (l.indent > indent) fail(l, "bad indentation")
                if (!isSeqItem(l.text)) break
                val rest = if (l.text == "-") "" else l.text.substring(2).trimStart()
                val offset = l.text.length - rest.length
                when {
                    rest.isEmpty() -> {
                        pos++
                        skipBlank()
                        out += if (pos < lines.size && lines[pos].indent > indent) block(lines[pos].indent) else null
                    }
                    isSeqItem(rest) || splitKey(rest) != null -> {
                        // "- key: value": the rest of this line is the first line of a block that starts further right.
                        l.indent = indent + offset
                        l.text = rest
                        out += block(l.indent)
                    }
                    else -> { pos++; out += scalarOrFlow(rest, l) }
                }
            }
            return out
        }

        private fun mapping(indent: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            while (true) {
                skipBlank()
                if (pos >= lines.size) break
                val l = lines[pos]
                if (l.indent < indent) break
                if (l.indent > indent) fail(l, "bad indentation")
                if (isSeqItem(l.text)) break
                val (key, rest) = splitKey(l.text) ?: fail(l, "expected 'key: value'")
                if (out.containsKey(key)) fail(l, "the key '$key' appears twice")
                when {
                    rest.isEmpty() -> {
                        pos++
                        skipBlank()
                        out[key] = when {
                            pos >= lines.size -> null
                            lines[pos].indent > indent -> block(lines[pos].indent)
                            lines[pos].indent == indent && isSeqItem(lines[pos].text) -> sequence(indent)
                            else -> null
                        }
                    }
                    rest[0] == '|' || rest[0] == '>' -> out[key] = blockText(l, rest, indent)
                    else -> { pos++; out[key] = scalarOrFlow(rest, l) }
                }
            }
            return out
        }

        /** `key: value` → (key, value text), or null when [text] is not a mapping entry. */
        private fun splitKey(text: String): Pair<String, String>? {
            if (text.isEmpty() || text[0] == '{' || text[0] == '[') return null
            if (text[0] == '"' || text[0] == '\'') {
                val (key, end) = try { quoted(text, 0, 0) } catch (_: YamlException) { return null }
                var i = end
                while (i < text.length && text[i] == ' ') i++
                if (i >= text.length || text[i] != ':') return null
                if (i + 1 < text.length && text[i + 1] != ' ') return null
                return key to text.substring(i + 1).trim()
            }
            var i = 0
            while (i < text.length) {
                if (text[i] == ':' && (i + 1 == text.length || text[i + 1] == ' ')) {
                    return text.substring(0, i).trim() to text.substring(i + 1).trim()
                }
                i++
            }
            return null
        }

        private fun blockText(l: Line, indicator: String, parentIndent: Int): String {
            val folded = indicator[0] == '>'
            val chomp = indicator.substring(1).trim()
            if (chomp.isNotEmpty() && chomp != "-" && chomp != "+") fail(l, "unsupported block text indicator '$indicator'")
            pos++
            val body = ArrayList<String>()
            var blockIndent = -1
            while (pos < lines.size) {
                val raw = lines[pos].raw
                if (raw.isBlank()) { body += ""; pos++; continue }
                var ind = 0
                while (ind < raw.length && raw[ind] == ' ') ind++
                if (ind <= parentIndent) break
                if (blockIndent < 0) blockIndent = ind
                body += raw.substring(minOf(blockIndent, ind))
                pos++
            }
            while (body.isNotEmpty() && body.last().isEmpty()) body.removeAt(body.size - 1)
            if (body.isEmpty()) return ""
            val sb = StringBuilder()
            if (!folded) {
                sb.append(body.joinToString("\n"))
            } else {
                for (line in body) {
                    if (line.isEmpty()) sb.append('\n')
                    else {
                        if (sb.isNotEmpty() && sb.last() != '\n') sb.append(' ')
                        sb.append(line)
                    }
                }
            }
            if (chomp != "-") sb.append('\n')
            return sb.toString()
        }

        private fun scalarOrFlow(text: String, l: Line): Any? = try {
            if (text.startsWith("{") || text.startsWith("[")) Flow(text).whole() else scalar(text)
        } catch (e: YamlException) {
            throw YamlException(l.no, e.message!!.substringAfter(": "))
        }
    }

    // ── Scalars ───────────────────────────────────────────────────────────────

    private val WHOLE = Regex("-?[0-9]+")
    private val DECIMAL = Regex("-?[0-9]+\\.[0-9]+")

    private fun scalar(text: String): Any? {
        if (text.startsWith("\"") || text.startsWith("'")) {
            val (value, end) = quoted(text, 0, 0)
            if (text.substring(end).isNotBlank()) throw YamlException(0, "unexpected text after the closing quote")
            return value
        }
        return when {
            text == "null" || text == "~" -> null
            text == "true" -> true
            text == "false" -> false
            WHOLE.matches(text) -> text.toLongOrNull() ?: text
            DECIMAL.matches(text) -> text.toDouble()
            else -> text
        }
    }

    /** The quoted text starting at [start] and the index just after its closing quote. */
    private fun quoted(s: String, start: Int, lineNo: Int): Pair<String, Int> {
        val q = s[start]
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length) {
            val c = s[i]
            if (q == '\'') {
                if (c == '\'') {
                    if (i + 1 < s.length && s[i + 1] == '\'') { sb.append('\''); i += 2; continue }
                    return sb.toString() to i + 1
                }
                sb.append(c); i++
            } else {
                if (c == '"') return sb.toString() to i + 1
                if (c == '\\') {
                    if (i + 1 >= s.length) break
                    when (val e = s[i + 1]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        '0' -> sb.append('\u0000')
                        'u' -> {
                            if (i + 6 > s.length) throw YamlException(lineNo, "bad \\u escape")
                            sb.append(s.substring(i + 2, i + 6).toIntOrNull(16)?.toChar() ?: throw YamlException(lineNo, "bad \\u escape"))
                            i += 4
                        }
                        else -> throw YamlException(lineNo, "unknown escape \\$e")
                    }
                    i += 2
                    continue
                }
                sb.append(c); i++
            }
        }
        throw YamlException(lineNo, "the quote is never closed")
    }

    /** Drops a trailing `# comment`: a `#` that starts the text or follows a space, outside quotes. */
    private fun stripComment(s: String): String {
        var quote = 0.toChar()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val atTokenStart = i == 0 || s[i - 1] == ' ' || s[i - 1] == ',' || s[i - 1] == '[' || s[i - 1] == '{' || s[i - 1] == ':'
            if (quote != 0.toChar()) {
                if (quote == '"' && c == '\\') i++
                else if (c == quote) {
                    if (quote == '\'' && i + 1 < s.length && s[i + 1] == '\'') i++ else quote = 0.toChar()
                }
            } else if ((c == '"' || c == '\'') && atTokenStart) {
                quote = c
            } else if (c == '#' && (i == 0 || s[i - 1] == ' ')) {
                return s.substring(0, i)
            }
            i++
        }
        return s
    }

    // ── Inline { } and [ ] ────────────────────────────────────────────────────

    private class Flow(private val s: String) {
        private var i = 0

        fun whole(): Any? {
            val v = value()
            skipWs()
            if (i < s.length) throw YamlException(0, "unexpected text after the closing bracket")
            return v
        }

        private fun skipWs() { while (i < s.length && s[i] == ' ') i++ }

        private fun value(): Any? {
            skipWs()
            if (i >= s.length) throw YamlException(0, "a value is missing")
            return when (s[i]) {
                '{' -> map()
                '[' -> list()
                '"', '\'' -> { val (v, end) = quoted(s, i, 0); i = end; v }
                else -> {
                    val start = i
                    while (i < s.length && s[i] != ',' && s[i] != '}' && s[i] != ']') i++
                    scalar(s.substring(start, i).trim())
                }
            }
        }

        private fun map(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            while (true) {
                skipWs()
                if (i >= s.length) throw YamlException(0, "the { is never closed")
                if (s[i] == '}') { i++; return out }
                val key: String = if (s[i] == '"' || s[i] == '\'') {
                    val (k, end) = quoted(s, i, 0); i = end; k
                } else {
                    val start = i
                    while (i < s.length && s[i] != ':' && s[i] != ',' && s[i] != '}') i++
                    s.substring(start, i).trim()
                }
                skipWs()
                if (i >= s.length || s[i] != ':') throw YamlException(0, "expected ':' after '$key'")
                i++
                if (out.containsKey(key)) throw YamlException(0, "the key '$key' appears twice")
                out[key] = value()
                skipWs()
                if (i < s.length && s[i] == ',') i++
            }
        }

        private fun list(): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            while (true) {
                skipWs()
                if (i >= s.length) throw YamlException(0, "the [ is never closed")
                if (s[i] == ']') { i++; return out }
                out += value()
                skipWs()
                if (i < s.length && s[i] == ',') i++
            }
        }
    }
}
