package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Increment 5 list continuation (R-LC-6, UC-LC-8): a "+" line attached to a
 * list item continues the item with its own paragraph; a standalone "+"
 * outside a list degrades to literal text (documented baseline change, plan
 * decision D5 - the plus-standalone fixture was updated accordingly).
 */
public class ListContinuationTest {

	@TempDir
	Path tempDir;

	private String render(String input) throws IOException {
		return new AsciidocHtmlRenderer().render(input, RenderOptions.simple(tempDir));
	}

	// UC-LC-8, R-LC-6
	@Test
	void testContinuationParagraphLivesInsideItem() throws IOException {
		String out = render("* One\n* Two\n+\nCont text.\n");
		assertTrue(out.contains("Cont text."), out);
		assertTrue(out.contains("<div class=\"paragraph\"><p>Cont text.</p>"), out);
		// the continuation must not close the list before the paragraph
		assertTrue(out.indexOf("</ul>") > out.indexOf("Cont text."), out);
	}

	// R-LC-6: standalone "+" outside a list renders as literal text.
	@Test
	void testStandalonePlusIsLiteralText() throws IOException {
		String out = render("before\n+\nafter\n");
		assertTrue(out.contains("<p>before</p>"), out);
		assertTrue(out.contains("<p>+</p>"), out);
		assertTrue(out.contains("<p>after</p>"), out);
	}

	// R-LC-6: multiple continuation lines form one paragraph inside the item.
	@Test
	void testMultiLineContinuationIsOneParagraph() throws IOException {
		String out = render("* Item\n+\nline one\nline two\n");
		assertTrue(out.contains("<p>line one\nline two</p>"), out);
		assertTrue(out.indexOf("</ul>") > out.indexOf("line two"), out);
	}

	// R-LC-6: an item after the continuation block is a separate item.
	@Test
	void testNextItemAfterContinuationIsSeparate() throws IOException {
		String out = render("* Item\n+\nCont text.\n* Next\n");
		assertTrue(out.contains("<li>Item<div class=\"paragraph\"><p>Cont text.</p>"), out);
		assertTrue(out.contains("<li>Next</li>"), out);
		assertTrue(out.indexOf("<li>Next</li>") > out.indexOf("Cont text."), out);
	}

	// R-LC-6 edge: a "+" that is not a bare line (e.g. "a + b") stays paragraph text.
	@Test
	void testPlusInsideTextIsNotContinuation() throws IOException {
		String out = render("* Item\na + b\n");
		assertFalse(out.contains("<div class=\"paragraph\">"), out);
	}
}