package app.letsdive.data

import app.letsdive.domain.AttachmentRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentCodecTest {
    @Test fun emptyRoundTrips() {
        assertEquals("", AttachmentCodec.encode(emptyList()))
        assertTrue(AttachmentCodec.decode("").isEmpty())
    }

    @Test fun roundTripWithSeparatorsInNames() {
        val input = listOf(
            AttachmentRef("content://x/1", "report: final (v2).pdf", "application/pdf", 12345L),
            AttachmentRef("content://x/2", "notes\nwith newline.md", null, null),
            AttachmentRef("content://x/3", "3:tricky", "text/plain", 0L),
        )
        assertEquals(input, AttachmentCodec.decode(AttachmentCodec.encode(input)))
    }

    @Test fun corruptTailIsIgnoredNotFatal() {
        val good = AttachmentCodec.encode(
            listOf(AttachmentRef("content://x/1", "a.txt", "text/plain", 1L)),
        )
        val decoded = AttachmentCodec.decode("$good" + "garbage-tail")
        assertEquals(1, decoded.size)
        assertEquals("a.txt", decoded[0].displayName)
    }
}
