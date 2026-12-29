package io.github.shoalapps.cuttlecinema.player

import java.util.Locale

/** Languages by their two-letter codes, whichever way a file or add-on writes them. */
object Languages {
    /** Where the older three-letter codes, which many files use, differ from the ones Java knows. */
    private val OLDER = mapOf(
        "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl", "fre" to "fr", "geo" to "ka",
        "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "may" to "ms", "per" to "fa", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
        // OpenSubtitles' own codes for kinds of Portuguese, Chinese and Spanish.
        "pob" to "pt", "pb" to "pt", "zht" to "zh", "zhe" to "zh", "spl" to "es", "spn" to "es",
        "iw" to "he", "in" to "id", "ji" to "yi", "scc" to "sr", "scr" to "hr",
    )

    private val byThree: Map<String, String> by lazy {
        Locale.getISOLanguages().mapNotNull { two -> runCatching { Locale.forLanguageTag(two).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { it to (OLDER[two] ?: two) } }.toMap() + OLDER
    }

    /** "eng", "en-GB" and "English" as "en". Null when it isn't a language the phone knows. */
    fun code(written: String?): String? {
        val text = written?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { null } ?: return null
        val main = text.split('-', '_').first()
        byThree[main]?.let { return it }
        if (main.length == 2 && main in two) return main
        return two.firstOrNull { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH).equals(text, true) }
    }

    private val two: Set<String> by lazy { Locale.getISOLanguages().filter { it.length == 2 }.map { OLDER[it] ?: it }.toSet() }

    /** Every way of writing [code] that mpv might find in a file. */
    fun spellings(code: String): String = (listOf(code) + byThree.filterValues { it == code }.keys).distinct().joinToString(",")

    /** To choose from: the phone's own first, then the rest by name. */
    fun choices(): List<String> {
        val own = code(Locale.getDefault().language)
        return listOfNotNull(own) + OFFERED.filter { it != own }.sortedBy { Tracks.languageName(it) }
    }

    private val OFFERED = ("ar bg bn ca cs da de el en es et eu fa fi fil fr gl he hi hr hu id is it ja ka ko lt lv mk ml ms nb nl pa pl pt ro ru " +
        "sk sl sq sr sv sw ta te th tr uk ur vi zh").split(' ')
}
