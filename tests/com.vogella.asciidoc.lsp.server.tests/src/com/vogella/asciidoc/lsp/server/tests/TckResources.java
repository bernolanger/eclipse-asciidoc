package com.vogella.asciidoc.lsp.server.tests;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Loads vendored TCK resources: classpath first (bundle jar), then the source checkout on
 * disk (Tycho test runs may serve resources differently). Shared by the TCK port tests.
 */
final class TckResources {

	private TckResources() {
	}

	static String load(String relativePath) {
		String resource = "/tck/" + relativePath;
		try (InputStream in = TckResources.class.getResourceAsStream(resource)) {
			if (in != null) {
				return new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}
		} catch (IOException e) {
			return fail("tck resource could not be read (" + resource + "): " + e);
		}
		Path dir = Path.of("").toAbsolutePath();
		while (dir != null) {
			Path candidate = dir.resolve("tests/com.vogella.asciidoc.lsp.server.tests/tck").resolve(relativePath);
			if (Files.isRegularFile(candidate)) {
				try {
					return Files.readString(candidate, StandardCharsets.UTF_8);
				} catch (IOException e) {
					return fail("tck resource could not be read (" + candidate + "): " + e);
				}
			}
			dir = dir.getParent();
		}
		return fail("tck resource not found on classpath (" + resource + ") or below "
				+ Path.of("").toAbsolutePath());
	}
}