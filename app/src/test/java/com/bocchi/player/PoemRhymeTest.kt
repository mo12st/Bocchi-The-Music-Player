package com.bocchi.player

import com.bocchi.player.data.lyrics.PoemRhyme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rhyme check behind the Jahili style. It has one job - keep a paragraph of
 * modern Arabic from wearing the label "شعر" - and it is deliberately too loose
 * to fail a real qasida, whose rhyme sits on the second hemistich and often on
 * a single consonant.
 */
class PoemRhymeTest {

    /** Real output from the model, 8 lines of a song rendered as a qasida fragment. */
    private val qasida = listOf(
        "بأرضِ نُعمانَ دارٌ لا يَريمُ بها",
        "لها لدى الركبِ ذِكرٌ ساطعُ السَّنَنِ",
        "أودتْ بفتيةِ قومٍ ضاقَ مُتَّسَعٌ",
        "وأنا الفتى ذاكَ، قد أودى بيَ الزَّمَنِ",
        "أمّي خَرَزْنَةُ أثوابٍ وقد نَسَجَتْ",
        "لي حُلّةً زُرْقَةً، والهمُّ في الكَفَنِ",
        "وأبي يُقامرُ في ليلٍ ويَتبَعُهُ",
        "رِكابُهُ في نواحي نُعمانَ، في المِحَنِ",
    )

    @Test
    fun `a qasida that rhymes only on every second line is verse`() {
        assertTrue(PoemRhyme.rhymes(qasida))
    }

    /**
     * Prose whose lines happen to end on the same letter would pass, and that is
     * the accepted cost of a check that must never reject a real qasida. The
     * sample here is prose as prose actually comes back: endings scattered.
     */
    @Test
    fun `a paragraph of modern arabic prose is not verse`() {
        val prose = listOf(
            "الترجمة دي بتقول إن الأغنية عن البيت اللي في نيو أورلينز",
            "واسمه الشمس الطالعة والناس هناك بتقول إنه خرّب حياة ناس كتير",
            "وأمي كانت بتخيط الهدوم وأبوي كان بيلعب قمار على الطاولة",
            "وكل ده حصل في نفس المكان",
        )
        assertFalse(PoemRhyme.rhymes(prose))
    }

    @Test
    fun `diacritics and punctuation do not hide the rhyme`() {
        val lines = listOf(
            "وقفَ الركبُ على الطَّلَلِ،",
            "وسألْتُ الصاحبَ عن الأَمَلِ!",
        )
        assertTrue(PoemRhyme.rhymes(lines))
    }

    @Test
    fun `one line is not judged at all`() {
        assertTrue(PoemRhyme.rhymes(listOf("بيتٌ واحدٌ لا قافيةَ له")))
        assertTrue(PoemRhyme.rhymes(emptyList()))
    }

    @Test
    fun `the hamza forms of alef count as one letter`() {
        assertEquals(PoemRhyme.ending("مدى"), PoemRhyme.ending("هُدًى"))
        assertEquals(PoemRhyme.ending("قَرَأَ"), PoemRhyme.ending("قَرَا"))
    }

    @Test
    fun `the ending is the last letter of the last word, not of the line`() {
        assertEquals('ن', PoemRhyme.ending("في المِحَنِ."))
    }
}
