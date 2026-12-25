package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Robustness skeleton (plan increment 1): deterministic seed, mutations of every fixture input
 * plus random strings from the structure-character alphabet. Every case must render without
 * throwing and within the per-case timeout - unknown constructs degrade gracefully.
 * Characterized golden comparison arrives with the TCK vendoring in increment 6; this class
 * only proves "never throws, always terminates". Dynamic tests instead of @ParameterizedTest
 * because junit-jupiter-params is not on the target platform and the manifest stays unchanged.
 */
public class FuzzRobustnessTest {

	/** Fixed seed: fuzz cases are reproducible across runs and machines. */
	private static final long SEED = 20261225L;

	/** Structure characters from the plan (AC-1.5) plus newlines for line-level mutations. */
	private static final String ALPHABET = "=*_`+ #^~|[]{}\\:<>/.-\n";

	private static final Duration PER_CASE_TIMEOUT = Duration.ofSeconds(5);

	@TempDir
	Path tempDir;

	// Unknown constructs render as plain text and never throw (R-LC-8).
	// UC-LC-10 (Teil, Skeleton; vollständig in Inc 6)
	@Timeout(60)
	@TestFactory
	Stream<DynamicTest> renderNeverThrowsAndTerminates() throws IOException {
		List<DynamicTest> cases = new ArrayList<>();
		for (Arguments args : fuzzCases()) {
			cases.add(DynamicTest.dynamicTest(args.label(), () -> {
				assertTimeout(PER_CASE_TIMEOUT, () -> assertDoesNotThrow(
						() -> new AsciidocHtmlRenderer().render(args.input(),
								RenderOptions.simple(tempDir)),
						"render threw for fuzz case " + args.label()));
			}));
		}
		return cases.stream();
	}

	private record Arguments(String label, String input) {
	}

	private List<Arguments> fuzzCases() throws IOException {
		List<Arguments> cases = new ArrayList<>();
		Random random = new Random(SEED);

		cases.add(new Arguments("empty", ""));
		cases.add(new Arguments("newlines-only", "\n\n\n"));
		cases.add(new Arguments("markers-only", "+\n<<<\n'''\n////\n////\n"));

		for (String name : FixtureDiffTest.fixtureNames()) {
			String input = FixtureDiffTest.loadFixture(name + ".adoc");
			cases.add(new Arguments(name + ":as-is", input));
			cases.add(new Arguments(name + ":delete-line", mutateDeleteLine(random, input)));
			cases.add(new Arguments(name + ":duplicate-line", mutateDuplicateLine(random, input)));
			cases.add(new Arguments(name + ":swap-lines", mutateSwapLines(random, input)));
			cases.add(new Arguments(name + ":flip-char", mutateFlipChar(random, input)));
			cases.add(new Arguments(name + ":truncate", mutateTruncate(random, input)));
		}

		for (int i = 0; i < 40; i++) {
			cases.add(new Arguments("random-junk-" + i, randomJunk(random)));
		}
		return cases;
	}

	private static List<String> linesOf(String input) {
		List<String> lines = new ArrayList<>(List.of(input.split("\n", -1)));
		if (lines.isEmpty()) {
			lines.add("");
		}
		return lines;
	}

	private static String mutateDeleteLine(Random random, String input) {
		List<String> lines = linesOf(input);
		lines.remove(random.nextInt(lines.size()));
		return String.join("\n", lines);
	}

	private static String mutateDuplicateLine(Random random, String input) {
		List<String> lines = linesOf(input);
		int index = random.nextInt(lines.size());
		lines.add(index, lines.get(index));
		return String.join("\n", lines);
	}

	private static String mutateSwapLines(Random random, String input) {
		List<String> lines = linesOf(input);
		if (lines.size() < 2) {
			return input;
		}
		int a = random.nextInt(lines.size());
		int b = random.nextInt(lines.size());
		String tmp = lines.set(a, lines.get(b));
		lines.set(b, tmp);
		return String.join("\n", lines);
	}

	private static String mutateFlipChar(Random random, String input) {
		if (input.isEmpty()) {
			return randomJunk(random);
		}
		int index = random.nextInt(input.length());
		return input.substring(0, index) + ALPHABET.charAt(random.nextInt(ALPHABET.length()))
				+ input.substring(index + 1);
	}

	private static String mutateTruncate(Random random, String input) {
		return input.substring(0, random.nextInt(input.length() + 1));
	}

	/** Random string from the structure alphabet, including blank lines. */
	private static String randomJunk(Random random) {
		int length = 1 + random.nextInt(80);
		StringBuilder sb = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return sb.toString();
	}
}