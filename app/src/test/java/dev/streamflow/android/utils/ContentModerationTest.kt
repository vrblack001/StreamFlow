package dev.streamflow.android.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentModerationTest {

    @Test
    fun `arabic women content detected when enabled`() {
        assertTrue(ContentModeration.isBlockedText("مكياج عيون ناعم للمبتدئات", true, false))
        assertTrue(ContentModeration.isBlockedText("عرض أزياء نسائي جديد", true, false))
        assertTrue(ContentModeration.isWomenContent("وصفات تجميل طبيعية"))
    }

    @Test
    fun `english women content detected`() {
        assertTrue(ContentModeration.isBlockedText("Easy Makeup Tutorial for Girls", true, false))
        assertTrue(ContentModeration.isBlockedText("Latest bridal dress designs", true, false))
    }

    @Test
    fun `women content allowed when toggle is off`() {
        assertFalse(ContentModeration.isBlockedText("Easy Makeup Tutorial for Girls", false, false))
        assertFalse(ContentModeration.isBlockedText("مكياج عيون ناعم", false, true))
    }

    @Test
    fun `music content detected in arabic and english`() {
        assertTrue(ContentModeration.isBlockedText("أغنية جديدة 2026", false, true))
        assertTrue(ContentModeration.isBlockedText("عزف بيانو هادئ", false, true))
        assertTrue(ContentModeration.isBlockedText("New Song Official Video", false, true))
        assertTrue(ContentModeration.isBlockedText("Relaxing guitar instrumental", false, true))
    }

    @Test
    fun `music negation is respected`() {
        assertFalse(ContentModeration.isMusicContent("أناشيد إسلامية بدون موسيقى"))
        assertFalse(ContentModeration.isMusicContent("Nasheed without music"))
        assertFalse(ContentModeration.isMusicContent("Quran recitation no music"))
    }

    @Test
    fun `word boundaries prevent false positives`() {
        // "عود" (lute) must not match inside "عودة" (return)
        assertFalse(ContentModeration.isMusicContent("عودة إلى المدرسة"))
        // "song" must not match inside "songbird"
        assertFalse(ContentModeration.isMusicContent("Songbird documentary"))
        // "dj" must not match inside "adjust"
        assertFalse(ContentModeration.isMusicContent("How to adjust camera settings"))
    }

    @Test
    fun `arabic diacritics and letter variants are normalized`() {
        assertTrue(ContentModeration.isWomenContent("مَكْيَاج"))
        assertTrue(ContentModeration.isMusicContent("أُغْنِيَة"))
        assertTrue(ContentModeration.isMusicContent("موسيقى"))
    }

    @Test
    fun `regular islamic educational titles are not blocked`() {
        assertFalse(ContentModeration.isBlockedText("تلاوة سورة البقرة", true, true))
        assertFalse(ContentModeration.isBlockedText("دروس في العقيدة والفقه", true, true))
        assertFalse(ContentModeration.isBlockedText("Understanding Tawheed - Lesson 1", true, true))
    }
}
