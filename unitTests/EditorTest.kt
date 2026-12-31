package org.smartiscan.notes.model

import org.junit.Assert.*
import org.junit.Test
import org.smartiscan.notes.NoteFactory

class EditorTest {
    private val name = "Notes_42.jpg"
    private val description = "name=a b & < >\n下一行"
    private val tag = ImageTag.build(480, 320, description, name)

    @Test fun attachmentWithEquals() {
        val parsed = requireNotNull(ImageTag.parse(tag))
        assertEquals(description, parsed.describe)
        assertEquals(name, parsed.name)
        assertEquals(name, ImageTag.firstImageName(tag))
    }

    @Test fun searchDecodedCaptionOnly() {
        assertTrue(DetailText.isContainsSearchText(tag, "A b"))
        assertFalse(DetailText.isContainsSearchText(tag, name))
    }

    @Test fun consecutiveImagesRoundTrip() {
        val raw = "$tag$tag\n\n# Title\n$tag"
        val entries = NoteParagraph.parseMarkdownEdit(raw)
        assertEquals(3, entries.count { it.isImage })
        assertEquals(raw, NoteParagraph.serializeMarkdownEdit(entries))
    }

    @Test fun malformedImageSurvivesEdit() {
        val raw = "<image w=99999999999999 h=1 describe= name=$name>"
        assertEquals(raw, NoteParagraph.serializeMarkdownEdit(NoteParagraph.parseMarkdownEdit(raw)))
    }

    @Test fun markdownPreviewPreservesInlineBold() {
        val raw = "# Head\n- A **bold** line\n> quote"
        val rows = NoteParagraph.parseMarkdown(raw)
        assertEquals(listOf(3, 5, 4), rows.map { it.type })
        assertEquals(listOf(RtfStyle.NoteRange(2, 4)), rows[1].bold)
        assertEquals(raw, NoteParagraph.serializeMarkdown(rows))
    }

    @Test fun limitsRespectCodePointsAndLines() {
        assertEquals(3000, NoteFactory.limitText("a\n".repeat(3010)).lines().size)
        val head = "a".repeat(29999)
        assertEquals(head, NoteFactory.limitText(head + "😀"))
    }
}
