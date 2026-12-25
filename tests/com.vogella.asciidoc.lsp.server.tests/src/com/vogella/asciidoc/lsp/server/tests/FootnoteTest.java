package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.AsciidocDocumentModel;
import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Increment 5 footnotes (R-LC-5, UC-LC-7): footnote definitions and references
 * render as superscript endnote markers with an endnote list at the document
 * end; reused ids keep their original number. Characterized through the public
 * render() API like the other inline-syntax tests.
 */
public class FootnoteTest {

	@TempDir
	Path tempDir;

	private String render(String input) throws IOException {
		return new AsciidocHtmlRenderer().render(input, RenderOptions.simple(tempDir));
	}

	// UC-LC-7, R-LC-5
	@Test
	void testAnonymousFootnoteGetsNumberAndEndnote() throws IOException {
		String out = render("Text with footnote:[Plain note] here.");
		assertTrue(out.contains("<sup class=\"footnote\" id=\"fnref-1\"><a href=\"#fn-1\">1</a></sup>"), out);
		assertTrue(out.contains("<div class=\"footnotes\">\n<hr>\n<ol>\n<li id=\"fn-1\">Plain note</li>\n</ol>\n</div>\n"), out);
	}

	// UC-LC-7, R-LC-5
	@Test
	void testFootnoteTextProcessesMarkup() throws IOException {
		String out = render("Text footnote:note1[Reusable *note*].");
		assertTrue(out.contains("<li id=\"fn-1\">Reusable <strong>note</strong></li>"), out);
	}

	// UC-LC-7
	@Test
	void testReuseKeepsOriginalNumberAndIgnoresNewText() throws IOException {
		String out = render("First footnote:note1[Original *note*]. Later footnote:note1[different text].");
		assertTrue(out.contains("<li id=\"fn-1\">Original <strong>note</strong></li>"), out);
		assertFalse(out.contains("different text"), out);
		assertFalse(out.contains("fn-2"), out);
		// the reference reuses number 1
		assertEquals(2, countOccurrences(out, "<a href=\"#fn-1\">1</a></sup>"), out);
	}

	@Test
	void testSequentialNumbering() throws IOException {
		String out = render("a footnote:[First] b footnote:[Second]");
		assertTrue(out.contains("<li id=\"fn-1\">First</li>"), out);
		assertTrue(out.contains("<li id=\"fn-2\">Second</li>"), out);
	}

	// R-LC-5: footnotes in headings render as literal text and are not collected.
	@Test
	void testFootnoteInHeadingStaysLiteral() throws IOException {
		String out = render("= Title footnote:[x]\n\nbody\n");
		assertTrue(out.contains("footnote:[x]"), out);
		assertFalse(out.contains("<sup class=\"footnote\""), out);
		assertFalse(out.contains("class=\"footnotes\""), out);
	}

	// R-LC-8: references to undefined ids and empty invocations degrade to literal text.
	@Test
	void testUndefinedReferenceStaysLiteral() throws IOException {
		String out = render("See footnote:nope[] here.");
		assertTrue(out.contains("footnote:nope[]"), out);
		assertFalse(out.contains("class=\"footnotes\""), out);
	}

	@Test
	void testEmptyInvocationStaysLiteral() throws IOException {
		String out = render("Empty footnote:[] here.");
		assertTrue(out.contains("footnote:[]"), out);
		assertFalse(out.contains("class=\"footnotes\""), out);
	}

	// Footnotes are LSP-invisible: the document model must not expose them as macros.
	@Test
	void testFootnoteNotAnLspMacro() {
		AsciidocDocumentModel model = new AsciidocDocumentModel("Text footnote:[note] more.\n");
		assertEquals(0, model.getMacros().size());
	}

	private static int countOccurrences(String text, String needle) {
		int count = 0;
		int idx = text.indexOf(needle);
		while (idx >= 0) {
			count++;
			idx = text.indexOf(needle, idx + needle.length());
		}
		return count;
	}
}