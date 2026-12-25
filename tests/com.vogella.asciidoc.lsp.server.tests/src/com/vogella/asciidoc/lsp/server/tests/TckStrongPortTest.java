package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vogella.asciidoc.lsp.server.parser.InlineNode;
import com.vogella.asciidoc.lsp.server.parser.InlineTokenizer;

/**
 * Acceptance port of the Eclipse AsciiDoc TCK strong-span suite (vendored under tck/, see
 * tck/README.adoc for provenance and license). Each test feeds the TCK input to
 * {@link InlineTokenizer} and compares the node tree against the expected ASG: text content,
 * markup tag, nesting and the exact source span of every span and text node. The ASG
 * "form" (constrained/unconstrained) is not directly observable in the node tree - both forms
 * produce the same tag - but the boundary edge cases (adjacent letter/digit/punctuation,
 * unclosed, first-match-wins, nested forms) pin the rule behaviour structurally.
 *
 * Resource names are an explicit list (plan decision D4 - no classpath scanning), same
 * convention as {@link FixtureDiffTest}.
 */
public class TckStrongPortTest {

	/** The strong-suite tests this port covers; constrained-multiple-lines is the exception below. */
	static List<String> strongTestNames() {
		return List.of(
				"constrained-containing-unconstrained",
				"constrained-empty",
				"constrained-enclosed-in-punctuation",
				"constrained-followed-by-digit",
				"constrained-followed-by-letter",
				"constrained-followed-by-non-ascii-letter",
				"constrained-multiple-spans",
				"constrained-multiple-words",
				"constrained-multiple-words-in-sentence",
				"constrained-preceded-by-digit",
				"constrained-preceded-by-letter",
				"constrained-preceded-by-non-ascii-letter",
				"constrained-single-char",
				"constrained-single-word",
				"constrained-single-word-in-sentence",
				"constrained-space-after-opening-mark",
				"constrained-space-before-closing-mark",
				"constrained-unclosed",
				"unconstrained-containing-constrained",
				"unconstrained-first-char-word",
				"unconstrained-first-char-words-in-sentence",
				"unconstrained-first-match-wins",
				"unconstrained-multiple-words-in-sentence",
				"unconstrained-single-word",
				"unconstrained-unclosed",
				"unconstrained-within-word");
	}

	// R-LC-3, UC-LC-10 (Teil: strong-span-Abnamesuite; volle TCK-Integration in Inc 6)
	@TestFactory
	Stream<DynamicTest> strongSpansMatchTckExpectations() {
		Stream<DynamicTest> strong = strongTestNames().stream()
				.map(name -> DynamicTest.dynamicTest(name, () -> assertTckCase("inline/span/strong/" + name)));
		Stream<DynamicTest> noMarkup = Stream
				.of(DynamicTest.dynamicTest("no-markup/single-word", () -> assertTckCase("inline/no-markup/single-word")));
		return Stream.concat(strong, noMarkup);
	}

	/**
	 * Documented exception: the TCK expects a constrained strong span to cross a line break
	 * ({@code *strong\nstill strong*}). Our pipeline substitutes inline markup line by line
	 * (AsciidocHtmlRenderer.appendParagraph, AsciidocDocumentModel) and the quote regexes do
	 * not match across \n, so a cross-line span cannot be produced. This predates increment 4b
	 * (the regex chain was carried over 1:1); fixing it is an architecture change (join
	 * paragraph lines before inline(), or DOTALL + model changes), not a tokenizer bug fix -
	 * it belongs to Inc 5/6 with the Asciidoctor oracle.
	 */
	@Disabled("cross-line constrained spans need paragraph-level inline substitution (Inc 5/6)")
	@Test
	void constrainedMultipleLines() throws Exception {
		assertTckCase("inline/span/strong/constrained-multiple-lines");
	}

	private static void assertTckCase(String resourceBase) throws Exception {
		String input = loadTck(resourceBase + "-input.adoc");
		if (input.endsWith("\n")) {
			// the file's trailing newline is not part of the expected ASG
			input = input.substring(0, input.length() - 1);
		}
		JsonArray expected = JsonParser.parseString(loadTck(resourceBase + "-output.json")).getAsJsonArray();
		List<InlineNode> actual = InlineTokenizer.tokenize(input, Map.of());
		assertExpected(expected, actual, resourceBase, "$");
	}

	private static void assertExpected(JsonArray expected, List<InlineNode> actual, String resourceBase, String path) {
		assertEquals(expected.size(), actual.size(), resourceBase + path + ": node count differs");
		for (int i = 0; i < expected.size(); i++) {
			JsonObject node = expected.get(i).getAsJsonObject();
			InlineNode actualNode = actual.get(i);
			String at = path + "[" + i + "]";
			switch (node.get("name").getAsString()) {
			case "text" -> {
				assertInstanceOf(InlineNode.Raw.class, actualNode, resourceBase + at + ": expected a text node");
				InlineNode.Raw raw = (InlineNode.Raw) actualNode;
				assertEquals(node.get("value").getAsString(), raw.text(), resourceBase + at + ": text differs");
				assertLocation(resourceBase, at, node, raw.srcStart(), raw.srcEnd());
			}
			case "span" -> {
				assertInstanceOf(InlineNode.Markup.class, actualNode, resourceBase + at + ": expected a span");
				InlineNode.Markup markup = (InlineNode.Markup) actualNode;
				assertEquals(node.get("variant").getAsString(), markup.tag(),
						resourceBase + at + ": span variant differs");
				assertLocation(resourceBase, at, node, markup.srcStart(), markup.srcEnd());
				assertExpected(node.get("inlines").getAsJsonArray(), markup.children(), resourceBase, at);
			}
			default -> fail(resourceBase + at + ": unexpected ASG node name '" + node.get("name").getAsString() + "'");
			}
		}
	}

	/**
	 * ASG locations are 1-based with an inclusive end column; our source offsets are 0-based
	 * and exclusive, so [startCol-1, endCol) must match srcStart/srcEnd exactly.
	 */
	private static void assertLocation(String resourceBase, String at, JsonObject node, int srcStart, int srcEnd) {
		JsonArray location = node.get("location").getAsJsonArray();
		JsonObject from = location.get(0).getAsJsonObject();
		JsonObject to = location.get(1).getAsJsonObject();
		if (from.get("line").getAsInt() != 1 || to.get("line").getAsInt() != 1) {
			fail(resourceBase + at + ": multi-line expectation - this port only covers single-line cases");
		}
		assertEquals(from.get("col").getAsInt() - 1, srcStart, resourceBase + at + ": span start differs");
		assertEquals(to.get("col").getAsInt(), srcEnd, resourceBase + at + ": span end differs");
	}

	/** Loads a vendored TCK resource; same classloader-first + disk-fallback as FixtureDiffTest. */
	private static String loadTck(String relativePath) throws IOException {
		String resource = "/tck/" + relativePath;
		try (InputStream in = TckStrongPortTest.class.getResourceAsStream(resource)) {
			if (in != null) {
				return new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}
		}
		Path dir = Path.of("").toAbsolutePath();
		while (dir != null) {
			Path candidate = dir.resolve("tests/com.vogella.asciidoc.lsp.server.tests/tck").resolve(relativePath);
			if (Files.isRegularFile(candidate)) {
				return Files.readString(candidate, StandardCharsets.UTF_8);
			}
			dir = dir.getParent();
		}
		return fail("tck resource not found on classpath (" + resource + ") or below "
				+ Path.of("").toAbsolutePath());
	}
}