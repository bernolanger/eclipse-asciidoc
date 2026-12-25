package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Increment 4a: backslash escapes (R-LC-1) and inline passthrough extraction (R-LC-2),
 * exercised through the public render API. Quotes, replacements and macros stay in the
 * renderer's applyInline chain until increment 4b.
 */
public class EscapingPassthroughTest {

	@TempDir
	Path tempDir;

	private String render(String text) {
		return new AsciidocHtmlRenderer().render(text, RenderOptions.simple(tempDir));
	}

	// UC-LC-1
	@Test
	public void escapedMarkupStaysLiteral() {
		String html = render("Use \\*Stars\\* carefully");
		assertTrue(html.contains("<p>Use *Stars* carefully</p>"), html);
		assertFalse(html.contains("<strong>"), html);
	}

	// UC-LC-1
	@Test
	public void escapingWorksInListItemsAndTableCells() {
		String html = render("* \\*item\\*\n\n|===\n| \\*cell\\*\n|===");
		assertTrue(html.contains("<li>*item*</li>"), html);
		assertTrue(html.contains("<td>*cell*</td>"), html);
		assertFalse(html.contains("<strong>"), html);
	}

	// UC-LC-2
	@Test
	public void escapedAttributeReferenceStaysLiteral() {
		String html = render(":name: value\n\nUse \\{name} here, not the value.");
		assertTrue(html.contains("Use {name} here"), html);
		assertFalse(html.contains("Use value here"), html);
	}

	// UC-LC-3
	@Test
	public void rawAndMacroPassthroughsKeepMarkup() {
		String html = render("+++<b>raw</b>+++\n\npass:[<i>italic</i>]");
		assertTrue(html.contains("<p><b>raw</b>"), html);
		assertTrue(html.contains("<p><i>italic</i>"), html);
		assertFalse(html.contains("&lt;b&gt;raw"), html);
	}

	// UC-LC-4
	@Test
	public void characterDataPassthroughEscapesOnlyHtmlSpecials() {
		String html = render("+<b>bold</b>+");
		assertTrue(html.contains("&lt;b&gt;bold&lt;/b&gt;"), html);
		assertFalse(html.contains("<strong>"), html);
		assertFalse(html.contains("<code>"), html);
	}

	// Two backslashes yield one literal backslash; a backslash before a
	// non-escapable character (Windows path) stays untouched (R-LC-1).
	@Test
	public void backslashEscapesBackslashAndSurvivesPaths() {
		String html = render("a\\\\b and C:\\dir\\file.txt");
		assertTrue(html.contains("a\\b and C:\\dir\\file.txt"), html);
	}

	// A literal plus is written \+ and must not open a passthrough (R-LC-1).
	@Test
	public void escapedPlusStaysLiteral() {
		String html = render("write \\+ here");
		assertTrue(html.contains("write + here"), html);
	}

	// Escaping the markup starters themselves removes the backslash (R-LC-1).
	@Test
	public void escapedAngleBracketsRenderAsEntities() {
		String html = render("\\<b\\>");
		assertTrue(html.contains("&lt;b&gt;"), html);
		assertFalse(html.contains("<b>"), html);
	}

	// No substitution of any kind happens inside a passthrough (R-LC-2) -
	// quotes and attribute references stay literal.
	@Test
	public void noSubstitutionsInsidePassthrough() {
		String html = render(":name: value\n\n++{name}++ and +++**raw**+++");
		assertTrue(html.contains("{name}"), html);
		assertFalse(html.contains("value"), html);
		assertTrue(html.contains("**raw**"), html);
		assertFalse(html.contains("<strong>"), html);
	}

	// An unclosed passthrough degrades to literal text, never throws (R-LC-8).
	@Test
	public void unclosedPassthroughDegradesToLiteral() {
		String html = render("open + tag here");
		assertTrue(html.contains("open + tag here"), html);
	}
}