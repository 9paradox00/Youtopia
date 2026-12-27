package io.github.youtopia.tv

import java.io.Reader
import org.json.JSONArray

/**
 * Reads what comes from a TV: lists of events one after another, each with its length before it. The length isn't needed,
 * a list is over where its last bracket is.
 */
internal class TvEventReader(private val reader: Reader) {
    /** @return the next list as soon as it's there, null at the end */
    fun next(): JSONArray? {
        val text = StringBuilder()
        var depth = 0
        var isInString = false
        var isEscaped = false
        while (true) {
            val char = reader.read().also { if (it < 0) return null }.toChar()
            if (depth == 0 && char != '[') continue
            text.append(char)
            when {
                isEscaped -> isEscaped = false
                isInString -> if (char == '\\') isEscaped = true else if (char == '"') isInString = false
                char == '"' -> isInString = true
                char == '[' || char == '{' -> depth++
                char == ']' || char == '}' -> if (--depth == 0) return JSONArray(text.toString())
            }
        }
    }
}
