package app.letsdive.core.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 11 attachment summaries: zip guards, apk inspect, honest limits. */
class AttachmentSummaryTest {

    @Test
    fun `classifies kinds`() {
        assertEquals(AttachmentKind.TEXT, AttachmentClassifier.classify("a.md", null))
        assertEquals(AttachmentKind.TEXT, AttachmentClassifier.classify("a.csv", "text/csv"))
        assertEquals(AttachmentKind.ZIP, AttachmentClassifier.classify("a.zip", null))
        assertEquals(AttachmentKind.APK, AttachmentClassifier.classify("a.apk", null))
        assertEquals(AttachmentKind.IMAGE, AttachmentClassifier.classify("a.png", null))
        assertEquals(AttachmentKind.PDF, AttachmentClassifier.classify("a.pdf", null))
    }

    @Test
    fun `zip summary lists and flags unsafe entries`() {
        val summary = ZipSummary.summarize(
            "bundle.zip",
            listOf(
                ZipEntryInfo("readme.md", 120, false),
                ZipEntryInfo("../evil.txt", 10, false),
                ZipEntryInfo("/abs.txt", 10, false),
                ZipEntryInfo("readme.md", 130, false),
            ),
        )
        assertTrue(summary.contains("4 entries"))
        assertTrue(summary.contains("Unsafe entries skipped"))
        assertTrue(summary.contains("path traversal"))
        assertTrue(summary.contains("Duplicate names"))
        assertFalse(ZipSummary.readableTextEntry(ZipEntryInfo("../x.md", 10, false)))
        assertTrue(ZipSummary.readableTextEntry(ZipEntryInfo("notes.md", 10, false)))
        assertFalse(
            ZipSummary.readableTextEntry(
                ZipEntryInfo("big.md", ZipSummary.MAX_ENTRY_READ_BYTES + 1, false),
            ),
        )
    }

    @Test
    fun `apk summary is inspection only`() {
        val summary = ApkSummary.summarize(
            "app.apk",
            ApkInfo(
                packageName = "com.example.app", versionName = "2.1",
                versionCode = 21, label = "Example",
                permissions = listOf("android.permission.CAMERA"),
                minSdk = 26, targetSdk = 35,
            ),
        )
        assertTrue(summary.contains("NOT installed"))
        assertTrue(summary.contains("com.example.app"))
        assertTrue(summary.contains("CAMERA"))
        assertTrue(ApkSummary.summarize("x.apk", null).contains("NOT installed"))
    }

    @Test
    fun `text csv and honest limits`() {
        assertTrue(TextSummary.summarize("a.txt", "hello").contains("hello"))
        val csv = TextSummary.summarizeCsv("a.csv", "name,age\nAsha,9\n")
        assertTrue(csv.contains("2 rows"))
        assertTrue(HonestLimits.image("p.png", false).contains("NOT inspected"))
        assertTrue(HonestLimits.pdf("d.pdf").contains("NOT inspected"))
    }
}
