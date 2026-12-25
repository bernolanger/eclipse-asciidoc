package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vogella.asciidoc.lsp.server.parser.Block;
import com.vogella.asciidoc.lsp.server.parser.BlockTree;
import com.vogella.asciidoc.lsp.server.parser.SharedParser;

// UC-LC-10 (Teil: Parser-Semantik laut asciidoctor-lang TCK + echtem @asciidoctor/core-Oracle)
class ParagraphInterruptTest {

	// A heading and a list marker do not interrupt a running paragraph
	// (TCK block/paragraph/non-interrupting-lines; verified against Asciidoctor 3.x).
	@Test
	void headingAndListLineDoNotInterruptParagraph() {
		BlockTree tree = SharedParser.parseUnresolved("""
				A paragraph is not interrupted by the following lines.
				* not a list item
				== Not a heading
				""");
		assertEquals(1, tree.blocks().size(), "expected a single block, got " + tree.blocks());
		Block.Paragraph p = (Block.Paragraph) tree.blocks().get(0);
		assertEquals(List.of("A paragraph is not interrupted by the following lines.",
				"* not a list item", "== Not a heading"), p.lines());
	}

	// Same for a lone list marker line directly after a paragraph line.
	@Test
	void listLineAfterParagraphStaysInParagraph() {
		BlockTree tree = SharedParser.parseUnresolved("""
				Some text
				* still text
				""");
		assertEquals(1, tree.blocks().size(), "expected a single block, got " + tree.blocks());
		Block.Paragraph p = (Block.Paragraph) tree.blocks().get(0);
		assertEquals(List.of("Some text", "* still text"), p.lines());
	}

	// Sanity: a blank line still terminates the paragraph, so the heading becomes a section.
	@Test
	void blankLineStillSeparatesParagraphAndHeading() {
		BlockTree tree = SharedParser.parseUnresolved("""
				Some text

				== A real heading
				""");
		assertEquals(2, tree.blocks().size(), "expected paragraph + heading, got " + tree.blocks());
		assertEquals(Block.Paragraph.class, tree.blocks().get(0).getClass());
		Block.Heading h = (Block.Heading) tree.blocks().get(1);
		assertEquals(2, h.level());
		assertEquals("A real heading", h.title());
	}
}