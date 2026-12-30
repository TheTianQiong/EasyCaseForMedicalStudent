package app.easycase.core

/**
 * Superscript/subscript helpers for medical record body text, e.g. 4.5×10⁹/L, SpO₂, m².
 * Stored values use Unicode super/subscript characters so previews, export and sync keep the formatting.
 */
object ScienceText {
    private val superscript = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ',
    )
    private val subscript = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'o' to 'ₒ', 'x' to 'ₓ', 'h' to 'ₕ',
        'k' to 'ₖ', 'l' to 'ₗ', 'm' to 'ₘ', 'n' to 'ₙ', 'p' to 'ₚ',
        's' to 'ₛ', 't' to 'ₜ',
    )

    fun toSuperscript(text: String): String = convert(text, superscript) ?: text

    fun toSubscript(text: String): String = convert(text, subscript) ?: text

    fun canSuperscript(text: String): Boolean = text.isNotEmpty() && text.all { superscript.containsKey(it) }

    fun canSubscript(text: String): Boolean = text.isNotEmpty() && text.all { subscript.containsKey(it) }

    private fun convert(text: String, map: Map<Char, Char>): String? {
        if (text.isEmpty()) return null
        val out = StringBuilder(text.length)
        for (ch in text) {
            val mapped = map[ch] ?: return null
            out.append(mapped)
        }
        return out.toString()
    }

    /**
     * Converts convenient typing markers into Unicode script characters:
     * `10^9` / `10^-9` / `m^{2}` → `10⁹` / `10⁻⁹` / `m²`, `SpO_2` / `H_{2}O` → `SpO₂` / `H₂O`.
     * Already-Unicode text and unrelated underscores/carets are left untouched.
     */
    fun normalizeScientific(raw: String): String {
        var text = raw
        text = Regex("\\^\\{([^{}]+)\\}").replace(text) { m ->
            val body = m.groupValues[1]
            if (canSuperscript(body)) toSuperscript(body) else m.value
        }
        text = Regex("\\^([+-]?[0-9]+)").replace(text) { m ->
            val body = m.groupValues[1]
            if (canSuperscript(body)) toSuperscript(body) else m.value
        }
        text = Regex("_\\{([^{}]+)\\}").replace(text) { m ->
            val body = m.groupValues[1]
            if (canSubscript(body)) toSubscript(body) else m.value
        }
        text = Regex("_([0-9]+)").replace(text) { m ->
            val body = m.groupValues[1]
            if (canSubscript(body)) toSubscript(body) else m.value
        }
        return text
    }
}
