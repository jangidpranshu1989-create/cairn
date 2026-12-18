package app.kairo.core

/**
 * Text helpers for rendering (Section 8): split streaming text into prose / inline math / block math so LaTeX never
 * shows raw, turn simple inline LaTeX into Unicode, and strip markdown for 2-line previews.
 */
object MdText {
    sealed interface Seg { val text: String
        data class Prose(override val text: String) : Seg
        data class InlineMath(override val text: String) : Seg
        data class BlockMath(override val text: String) : Seg
        /** An unclosed `$$` while streaming: shown as a skeleton line, never as raw source. */
        data class PendingMath(override val text: String) : Seg
    }

    /**
     * Splits on `$$...$$`, `\[...\]` (block) and `$...$`, `\(...\)` (inline). Code spans and fences are left alone.
     * A single `$` followed by a digit or space ("₹50 and $20") is currency, not math.
     */
    fun split(src: String, streaming: Boolean = false): List<Seg> {
        val out = ArrayList<Seg>(); val prose = StringBuilder(); var i = 0
        fun flush() { if (prose.isNotEmpty()) { out += Seg.Prose(prose.toString()); prose.clear() } }
        while (i < src.length) {
            if (src.startsWith("```", i)) { val e = src.indexOf("```", i + 3); val end = if (e < 0) src.length else e + 3; prose.append(src, i, end); i = end; continue }
            if (src[i] == '`') { val e = src.indexOf('`', i + 1); if (e > 0) { prose.append(src, i, e + 1); i = e + 1; continue } }
            if (src[i] == '\\' && i + 1 < src.length && src[i + 1] == '$') { prose.append('$'); i += 2; continue }
            val block = when { src.startsWith("$$", i) -> "$$" to "$$"; src.startsWith("\\[", i) -> "\\[" to "\\]"; else -> null }
            if (block != null) {
                val e = src.indexOf(block.second, i + 2)
                if (e < 0) { flush(); val body = src.substring(i + 2); if (streaming) out += Seg.PendingMath(body) else out += Seg.BlockMath(body.trim()); return out }
                flush(); out += Seg.BlockMath(src.substring(i + 2, e).trim()); i = e + 2; continue
            }
            if (src.startsWith("\\(", i)) { val e = src.indexOf("\\)", i + 2); if (e > 0) { flush(); out += Seg.InlineMath(src.substring(i + 2, e).trim()); i = e + 2; continue } }
            if (src[i] == '$' && i + 1 < src.length && !src[i + 1].isWhitespace() && !src[i + 1].isDigit()) {
                val e = findInlineEnd(src, i + 1)
                if (e > 0) { flush(); out += Seg.InlineMath(src.substring(i + 1, e)); i = e + 1; continue }
                if (streaming && src.indexOf('\n', i) < 0) { flush(); out += Seg.PendingMath(src.substring(i + 1)); return out }
            }
            prose.append(src[i]); i++
        }
        flush(); return out
    }

    private fun findInlineEnd(s: String, from: Int): Int {
        var j = from
        while (j < s.length) { val c = s[j]; if (c == '\n') return -1; if (c == '\\') { j += 2; continue }
            if (c == '$' && !s[j - 1].isWhitespace() && (j + 1 >= s.length || !s[j + 1].isDigit())) return j; j++ }
        return -1
    }

    private val SYMBOLS = mapOf(
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "Delta" to "Δ", "epsilon" to "ε", "theta" to "θ", "lambda" to "λ", "mu" to "μ",
        "pi" to "π", "Pi" to "Π", "sigma" to "σ", "Sigma" to "Σ", "tau" to "τ", "phi" to "φ", "omega" to "ω", "Omega" to "Ω", "rho" to "ρ", "eta" to "η",
        "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠",
        "approx" to "≈", "equiv" to "≡", "infty" to "∞", "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "Rightarrow" to "⇒", "implies" to "⇒",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "cup" to "∪", "cap" to "∩", "forall" to "∀", "exists" to "∃", "partial" to "∂", "nabla" to "∇",
        "sum" to "∑", "prod" to "∏", "int" to "∫", "degree" to "°", "circ" to "°", "ldots" to "…", "dots" to "…", "cdots" to "⋯", "%" to "%", "," to " ", ";" to " ", "quad" to "  ",
        "rupee" to "₹", "neg" to "¬", "land" to "∧", "lor" to "∨", "angle" to "∠", "perp" to "⊥", "parallel" to "∥",
    )
    private val SUP = mapOf('0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹', '+' to '⁺', '-' to '⁻', 'n' to 'ⁿ', 'i' to 'ⁱ', '(' to '⁽', ')' to '⁾', 'x' to 'ˣ')
    private val SUB = mapOf('0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉', '+' to '₊', '-' to '₋', 'i' to 'ᵢ', 'n' to 'ₙ', 'x' to 'ₓ', 'a' to 'ₐ', 'e' to 'ₑ')

    /** Inline LaTeX to readable Unicode. Returns null when the expression is too complex; the caller then uses KaTeX. */
    fun latexToUnicode(tex: String): String? {
        var s = tex.trim()
        if (Regex("\\\\(begin|matrix|array|over|underbrace|overbrace|binom|lim_|cases)").containsMatchIn(s)) return null
        repeat(4) {
            s = s.replace(Regex("\\\\[dt]?frac\\{([^{}]*)\\}\\{([^{}]*)\\}")) { m -> val a = m.groupValues[1]; val b = m.groupValues[2]; "${wrap(a)}⁄${wrap(b)}".replace("⁄", "/") }
            s = s.replace(Regex("\\\\sqrt\\{([^{}]*)\\}")) { "√" + wrap(it.groupValues[1]) }
            s = s.replace(Regex("\\\\(text|mathrm|mathbf|mathit|operatorname|textbf)\\{([^{}]*)\\}")) { it.groupValues[2] }
        }
        var ok = true
        s = s.replace(Regex("\\^\\{([^{}]*)\\}|\\^(.)")) { m -> val g = m.groupValues[1].ifEmpty { m.groupValues[2] }; g.map { SUP[it] ?: run { ok = false; it } }.joinToString("") }
        s = s.replace(Regex("_\\{([^{}]*)\\}|_(.)")) { m -> val g = m.groupValues[1].ifEmpty { m.groupValues[2] }; g.map { SUB[it] ?: run { ok = false; it } }.joinToString("") }
        s = s.replace(Regex("\\\\([A-Za-z]+|[%,;])")) { m -> SYMBOLS[m.groupValues[1]] ?: run { ok = false; m.value } }
        if (!ok) return null
        s = s.replace("\\left", "").replace("\\right", "").replace("{", "").replace("}", "")
        if ('\\' in s) return null
        return s
    }
    private fun wrap(x: String) = if (x.length <= 1 || x.all { it.isLetterOrDigit() }) x else "($x)"

    /** Wide tables become cards: 4+ columns whose natural width is over 115% of the space. */
    fun tableAsCards(cols: Int, naturalWidth: Float, available: Float) = cols >= 4 && naturalWidth > available * 1.15f

    /** `> [!clash] a ¦ b ¦ 16:00 ¦ idA ¦ idB` as one plain line for previews, PDF and DOCX. */
    fun clashPlain(md: String) = md.replace(Regex("(?m)^\\s*>\\s?\\[!clash]\\s*(.*)$")) { m ->
        BriefComposer.parseClash(m.groupValues[1])?.let { "> [!warning] ⚠ ${it.a} × ${it.b} · ${it.at}" } ?: "" }

    /** Plain text for list previews and pushes: no `#`, `**`, links, code fences, tables or math source. */
    fun strip(md: String): String {
        var s = clashPlain(md)
        s = s.replace(Regex("```[\\s\\S]*?(```|$)"), " ")
        s = s.replace(Regex("\\$\\$[\\s\\S]*?(\\$\\$|$)"), " ").replace(Regex("\\\\\\[[\\s\\S]*?(\\\\\\]|$)"), " ")
        s = split(s).joinToString("") { seg -> when (seg) { is Seg.Prose -> seg.text; is Seg.InlineMath -> latexToUnicode(seg.text) ?: "…"; else -> " " } }
        s = s.replace(Regex("!\\[([^\\]]*)\\]\\([^)]*\\)"), "$1").replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        s = s.replace(Regex("\\s?\\[\\d{1,2}](?!\\()"), "") // source markers [1] are links in the app, noise in plain text
        s = s.replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "").replace(Regex("(?m)^\\s*>\\s?(\\[![A-Za-z]+\\]\\s*)?"), "")
        s = s.replace(Regex("(?m)^\\s*([-*+]|\\d+[.)])\\s+(\\[[ xX]\\]\\s*)?"), "").replace(Regex("(?m)^\\s*\\|?\\s*:?-{3,}.*$"), "")
        s = s.replace("|", " ").replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2").replace(Regex("(?<![\\w*])[*_](\\S(?:.*?\\S)?)[*_](?![\\w*])"), "$1")
        s = s.replace(Regex("~~(.+?)~~"), "$1").replace(Regex("`([^`]*)`"), "$1").replace(Regex("<[^>]+>"), "")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** First [n] lines-worth of preview, cut on a word. */
    fun preview(md: String, max: Int = 140): String { val p = strip(md); return if (p.length <= max) p else p.take(max).substringBeforeLast(' ') + "…" }
}
