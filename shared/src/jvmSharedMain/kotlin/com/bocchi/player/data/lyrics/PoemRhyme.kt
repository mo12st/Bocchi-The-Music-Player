package com.bocchi.player.data.lyrics

/**
 * Whether a model's Arabic answer reads as verse at all.
 *
 * This exists because of one specific lie: a translation labelled "شعر" that is
 * a paragraph of modern Arabic prose. The check is deliberately loose, and the
 * looseness is the design, not an oversight.
 *
 * A qasida rhymes on the second hemistich, so in a run of lines only every
 * second one carries the rhyme — and the rhyme itself is often a single
 * consonant with its case ending (السَّنَنِ، الزَّمَنِ، الكَفَنِ all rhyme on
 * ـنِ, and once the diacritics are stripped they share only the ن). Requiring a
 * majority of lines to agree, or two letters to agree, would reject correct
 * verse and send it back for a retry it does not need.
 *
 * So the rule is the weakest one that still separates verse from prose: if any
 * two lines end on the same letter, the answer is verse enough to wear the
 * label. Anything stricter belongs in the prompt, not in a check that can only
 * ever say no.
 */
object PoemRhyme {

    /**
     * The letters the rhyme turns on, folded together the way a reciter folds
     * them: the hamza forms of alef are one letter, ة and ه are one, and ى is
     * an alef maqsura. Without this, a qasida rhyming on the same sound reads
     * as two different sounds on the page.
     */
    private fun fold(letter: Char): Char = when (letter) {
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ة' -> 'ه'
        'ى' -> 'ي'
        else -> letter
    }

    private fun isLetter(letter: Char): Boolean = when (letter) {
        in '\u0621'..'\u063A', in '\u0641'..'\u064A', in '\u066E'..'\u06D3' -> true
        else -> false
    }

    /**
     * The letter a line rhymes on: the last Arabic letter of its last word,
     * with diacritics, tatweel and punctuation gone.
     */
    internal fun ending(line: String): Char? =
        line.lastOrNull { isLetter(it) }?.let(::fold)

    /**
     * True when at least two lines end on the same letter.
     *
     * Fewer than two lines cannot rhyme with anything, so they are accepted:
     * there is nothing to judge, and a retry would only burn a request.
     */
    fun rhymes(lines: List<String>): Boolean {
        val endings = lines.asSequence()
            .filter { it.isNotBlank() }
            .mapNotNull(::ending)
            .toList()
        if (endings.size < 2) return true
        return endings.size != endings.distinct().size
    }
}
