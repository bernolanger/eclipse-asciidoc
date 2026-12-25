package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Increment 4b inline syntax: quote nesting (UC-LC-5), character replacements
 * (UC-LC-6) and R-LC-3/R-LC-4 edges, characterized through the public
 * render() API. File-URI link/xref variants are unit-tested here with @TempDir
 * because their href embeds the machine-specific baseDir URI (not fixture-able).
 */
public class InlineSyntaxTest {

	@TempDir
	Path tempDir;

	private String render(String input) throws IOException {
		return new AsciidocHtmlRenderer().render(input, RenderOptions.simple(tempDir));
	}

	// UC-LC-5
	@Test
	void testStrongNestsEmAndCode() throws IOException {
		String out = render("*bold with _italic_* and `code`");
		assertTrue(out.contains("<strong>bold with <em>italic</em></strong>"), out);
		assertTrue(out.contains("<code>code</code>"), out);
	}

	// UC-LC-6
	@Test
	void testReplacementsInSentence() throws IOException {
		String out = render("(C) (TM) a -- b go... now ->");
		assertTrue(out.contains("\u00a9 \u2122"), out);
		assertTrue(out.contains("a\u2009\u2014\u2009b"), out);
		assertTrue(out.contains("go\u2026\u200b now \u2192"), out);
	}

	@Test
	void testWordBoundaryEmDashAndEllipsisAndArrows() throws IOException {
		String out = render("word--word => <- <=");
		assertTrue(out.contains("word\u2014\u200bword"), out);
		assertTrue(out.contains("\u21d2 \u2190 \u21d0"), out);
	}

	@Test
	void testApostropheReplacement() throws IOException {
		String out = render("Sam's book");
		assertTrue(out.contains("Sam\u2019s book"), out);
	}

	// Edge cases of constrained and unconstrained markup recognition (R-LC-3).
	@Test
	void testUnconstrainedQuotesAndMarks() throws IOException {
		String out = render("**strong** _em_ #mark# 2^10^ H~2~O");
		assertTrue(out.contains("<strong>strong</strong>"), out);
		assertTrue(out.contains("<em>em</em>"), out);
		assertTrue(out.contains("<mark>mark</mark>"), out);
		assertTrue(out.contains("2<sup>10</sup>"), out);
		assertTrue(out.contains("H<sub>2</sub>O"), out);
	}

	@Test
	void testConstrainedUnderscoreNotInsideWord() throws IOException {
		String out = render("snake_case_word stays plain");
		assertTrue(out.contains("snake_case_word stays plain"), out);
		assertFalse(out.contains("<em>"), out);
	}

	// TCK strong/no-markup port: é is a word character, constrained quotes
	// adjacent to it must stay plain text (UNICODE_CHARACTER_CLASS on the
	// constrained rules).
	@Test
	void testUnicodeWordBoundaryBlocksConstrainedQuotes() throws IOException {
		String star = render("café*strong* and *bold*était");
		assertTrue(star.contains("café*strong* and *bold*était"), star);
		assertFalse(star.contains("<strong>"), star);
		String under = render("café_case_word");
		assertTrue(under.contains("café_case_word"), under);
		assertFalse(under.contains("<em>"), under);
	}

	@Test
	void testUnclosedQuoteStaysLiteral() throws IOException {
		String out = render("*strong");
		assertTrue(out.contains("<p>*strong</p>"), out);
		assertFalse(out.contains("<strong>"), out);
	}

	// link/xref rendering (deterministic forms also pinned by the links fixture)
	@Test
	void testExternalLinkNotMangled() throws IOException {
		String out = render("link:https://example.org[Ex]");
		assertTrue(out.contains("<a href=\"https://example.org\">Ex</a>"), out);
	}

	@Test
	void testFileLinkUsesBaseDirUri() throws IOException {
		Files.writeString(tempDir.resolve("datei.adoc"), "= x\n");
		String out = render("link:datei.adoc[Text]");
		assertTrue(out.contains("href=\"file:"), out);
		assertTrue(out.contains("datei.adoc\">Text</a>"), out);
	}

	@Test
	void testXrefWithAdocAnchorUsesFragment() throws IOException {
		Files.writeString(tempDir.resolve("ziel.adoc"), "= x\n");
		String out = render("xref:ziel.adoc#abschnitt[]");
		assertTrue(out.contains("href=\"file:"), out);
		assertTrue(out.contains("#abschnitt\">ziel.adoc#abschnitt</a>"), out);
	}

	@Test
	void testXrefWithoutAdocIsInternalAnchor() throws IOException {
		String out = render("xref:intro[Link to section]");
		assertTrue(out.contains("<a href=\"#intro\">Link to section</a>"), out);
	}
}