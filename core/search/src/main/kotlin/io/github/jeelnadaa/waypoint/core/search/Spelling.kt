package io.github.jeelnadaa.waypoint.core.search

/** Forgives what people type: "chouk" for "chowk", "yogichowk" for "Yogi Chowk", "palnpur" for "Palanpur". */
internal object Spelling {
    /** Each line: ways to write one word. */
    private val same: Map<String, List<String>> = listOf(
        "chowk chouk chok chauk chawk chock", "nagar nager ngr", "society soc socity", "apartment appartment apt", "road rd", "circle cir circal", "bazar bazaar", "centre center",
        "laxmi lakshmi", "shree shri sri", "colony coloney", "bungalow bunglow bunglows", "street st", "market mkt", "gam gaam gaon", "darwaja darwaza", "patiya patia", "junction jn",
        "mandir temple", "masjid mosque", "gurudwara gurdwara", "krishna krushna", "vishwakarma vishvakarma", "swaminarayan swaminarayana", "residency residancy", "sector sec",
    ).map { it.split(' ') }.flatMap { words -> words.map { it to words } }.toMap()

    /** Endings that are written together with the name as often as apart. */
    private val glued = Regex("(\\p{L}{3,})(chowk|nagar|naka|circle|gam|road|park|society|bazar)")
    private val filler = setOf("in", "near", "at", "the", "of", "me", "to")

    /** The words that matter: "atm near vraj chowk" is atm, vraj, chowk. */
    fun important(words: List<String>): List<String> = words.filterNot { it in filler }.ifEmpty { words }

    private fun term(w: String, whole: Boolean = false): String {
        val forms = LinkedHashSet<String>()
        if (whole) {
            (same[w].orEmpty() + w).forEach { forms += "\"$it\"" }
            if (w.length >= 4 && w.endsWith("s")) forms += "\"${w.dropLast(1)}\""
            glued.matchEntire(w)?.let { m -> forms += "(\"${m.groupValues[1]}\" AND \"${m.groupValues[2]}\")" }
            return if (forms.size == 1) forms.first() else forms.joinToString(" OR ", "(", ")")
        }
        // Short forms ("st", "rd") only count as whole words: "st"* would match every "Star".
        (same[w].orEmpty()).forEach { forms += if (it.length <= 3) "\"$it\"" else "\"$it\"*" }
        forms += "\"$w\"*"
        // "karims" also means "Karim's", which the index holds as the word "karim".
        if (w.length >= 4 && w.endsWith("s")) forms += "\"${w.dropLast(1)}\""
        glued.matchEntire(w)?.let { m -> forms += "(\"${m.groupValues[1]}\"* AND \"${m.groupValues[2]}\"*)" }
        return if (forms.size == 1) forms.first() else forms.joinToString(" OR ", "(", ")")
    }

    /** Like [match] for words typed to their end. Finding a whole word is a hundred times quicker than finding a beginning. */
    fun whole(words: List<String>): String {
        val plain = words.joinToString(" AND ") { term(it, whole = true) }
        val joined = words.zipWithNext().mapIndexedNotNull { i, (a, b) ->
            if (a.length < 3 || b.length < 3) return@mapIndexedNotNull null
            (words.take(i).map { term(it, true) } + "\"$a$b\"" + words.drop(i + 2).map { term(it, true) }).joinToString(" AND ", "(", ")")
        }
        return if (joined.isEmpty()) plain else (listOf("($plain)") + joined).joinToString(" OR ")
    }

    /** The full-text query in which every word must appear, in any of its spellings, from its beginning. */
    fun match(words: List<String>): String {
        val plain = words.joinToString(" AND ") { term(it) }
        // "jakat naka" is also "jakatnaka".
        val joined = words.zipWithNext().mapIndexedNotNull { i, (a, b) ->
            if (a.length < 3 || b.length < 3) return@mapIndexedNotNull null
            (words.take(i).map { term(it) } + "\"$a$b\"*" + words.drop(i + 2).map { term(it) }).joinToString(" AND ", "(", ")")
        }
        return if (joined.isEmpty()) plain else (listOf("($plain)") + joined).joinToString(" OR ")
    }

    /** Everything that starts like one of the [words]: raw material for [likeness]. */
    fun loose(words: List<String>): String? = words.filter { it.length >= 4 && it !in same }.ifEmpty { words.filter { it.length >= 4 } }
        .takeIf { it.isNotEmpty() }?.joinToString(" OR ") { "\"${it.take(2)}\"*" }

    private fun plain(w: String) = same[w]?.first() ?: w

    /** One form for every spelling, without spaces. */
    fun key(name: String): String = name.split(' ').joinToString("") { plain(it) }

    /** How much of what was typed [text] contains, 0..1, allowing a typo per four letters. */
    fun likeness(typed: List<String>, text: String): Double {
        val have = text.split(' ').map(::plain)
        return typed.sumOf { w -> have.maxOfOrNull { similar(plain(w), it) } ?: 0.0 } / typed.size
    }

    private fun similar(typed: String, word: String): Double {
        if (word.startsWith(typed)) return 1.0
        if (typed.length < 4 || kotlin.math.abs(typed.length - word.length) > 2) return 0.0
        val d = distance(typed, word)
        return if (d <= typed.length / 4) 1.0 - d.toDouble() / typed.length else 0.0
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }
}
