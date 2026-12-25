package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Characterization baseline for {@link AsciidocHtmlRenderer}: every fixture pair
 * fixtures/&lt;name&gt;.adoc + fixtures/&lt;name&gt;.expected.html pins the CURRENT renderer output
 * (plan decision D5 - the expected files document the behavior as it is today, they are not a
 * spec). Behavior changes must come with a documented update of the expected file, so every
 * change is visible as a fixture diff.
 *
 * Fixture names are an explicit list (plan decision D4 - no classpath scanning). Dynamic tests
 * instead of @ParameterizedTest because junit-jupiter-params is not on the target platform and
 * the test bundle manifest stays unchanged.
 *
 * Convention: fixtures may include::include-part.adoc[]; the harness writes that file into the
 * temp baseDir before rendering, so includes resolve the same way in every test run.
 *
 * Deterministic link forms are characterized in the links fixture (bare https URL,
 * xref:, &lt;&lt;anchor&gt;&gt;, missing inline image). File-URI forms (link:&lt;file&gt;[...])
 * still embed the machine-specific temp baseDir URI and are covered by @TempDir unit
 * tests instead (InlineSyntaxTest).
 */
public class FixtureDiffTest {

	/** Explicit fixture list (D4): one entry per core construct of the baseline corpus. */
	static List<String> fixtureNames() {
		return List.of(
				"headings",
				"paragraph-linebreak",
				"attributes",
				"table",
				"lists",
				"delimited-blocks",
				"admonitions",
				"image",
				"include",
				"comment-thematic-break",
				"inline",
				// Inc 5, documented baseline change per D5 (R-LC-6): a standalone "+" now
				// renders as literal text "<p>+</p>" instead of being silently skipped.
				"plus-standalone",
				// Indented "[attr]"-type lines used to hang the parser (R-LC-8: starts match
				// RAW, breaksParagraph STRIPPED); they must degrade to plain paragraph text.
				"indented-attr-block",
				// Inc 4a (R-LC-1/R-LC-2, UC-LC-1..4): backslash escapes and inline passthroughs.
				"escaping",
				"passthroughs",
				// Inc 4b (R-LC-3/R-LC-4, UC-LC-5/6/9): quote nesting, character replacements,
				// deterministic link/xref/anchor/inline-image rendering, escaped macro literals.
				"quotes",
				"replacements",
				"links",
				"escaped-macro",
				// Inc 5 (R-LC-5/UC-LC-7, R-LC-6/UC-LC-8): footnotes and list continuation.
				"footnotes",
				"list-continuation");
	}

	@TempDir
	Path tempDir;

	@TestFactory
	Stream<DynamicTest> fixtureRendersAsExpected() {
		return fixtureNames().stream().map(name -> DynamicTest.dynamicTest(name, () -> {
			String input = loadFixture(name + ".adoc");
			String expected = loadFixture(name + ".expected.html");
			Files.writeString(tempDir.resolve("include-part.adoc"), "Included **content**.\n",
					StandardCharsets.UTF_8);

			// Render must always terminate (R-LC-8) - a hanging parser fails the test
			// with a clear message instead of hanging the build (e.g. indented "[attr]").
			String actual = assertTimeoutPreemptively(Duration.ofSeconds(30),
					() -> new AsciidocHtmlRenderer().render(input, RenderOptions.simple(tempDir)));

			assertEquals(expected, actual, "fixture " + name + " differs from baseline");
		}));
	}

	/**
	 * Loads a fixture resource: classloader first (bundle jar / bin dir in Tycho runs),
	 * fallback walks up from the working directory to the test bundle source location
	 * (plan section 7). Package-visible for reuse in {@link FuzzRobustnessTest}.
	 */
	static String loadFixture(String relativePath) throws IOException {
		String resource = "/fixtures/" + relativePath;
		try (InputStream in = FixtureDiffTest.class.getResourceAsStream(resource)) {
			if (in != null) {
				return new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}
		}
		Path fromDisk = locateOnDisk(relativePath);
		if (fromDisk != null) {
			return Files.readString(fromDisk, StandardCharsets.UTF_8);
		}
		return fail("fixture not found on classpath (" + resource + ") or below "
				+ Path.of("").toAbsolutePath());
	}

	private static Path locateOnDisk(String relativePath) {
		Path dir = Path.of("").toAbsolutePath();
		while (dir != null) {
			Path candidate = dir.resolve("tests/com.vogella.asciidoc.lsp.server.tests/fixtures")
					.resolve(relativePath);
			if (Files.isRegularFile(candidate)) {
				return candidate;
			}
			dir = dir.getParent();
		}
		return null;
	}
}