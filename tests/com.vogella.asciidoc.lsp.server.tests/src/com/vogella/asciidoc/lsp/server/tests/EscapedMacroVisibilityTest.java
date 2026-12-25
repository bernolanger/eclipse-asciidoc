package com.vogella.asciidoc.lsp.server.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;

import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.DocumentLink;
import org.eclipse.lsp4j.DocumentLinkParams;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.TextDocumentItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vogella.asciidoc.lsp.server.AsciidocLanguageServer;
import com.vogella.asciidoc.lsp.server.AsciidocTextDocumentService;
import com.vogella.asciidoc.lsp.server.render.AsciidocHtmlRenderer;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * UC-LC-9: a backslash-escaped macro invocation renders as literal text and is
 * invisible to the LSP document-link feature.
 * <p>
 * The escaped-macro recognition is shared syntax knowledge - identical in
 * the LSP features and the preview (same InlineTokenizer); rule R-LC-7 of
 * the feature doc covers it.
 */
public class EscapedMacroVisibilityTest {

	@TempDir
	Path tempDir;

	private AsciidocTextDocumentService service;
	private String docUri;

	@BeforeEach
	void setUp() {
		AsciidocLanguageServer server = new AsciidocLanguageServer();
		service = (AsciidocTextDocumentService) server.getTextDocumentService();
		docUri = tempDir.resolve("test.adoc").toUri().toString();
	}

	private List<DocumentLink> getLinks(String content) throws InterruptedException, ExecutionException {
		service.didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(docUri, "asciidoc", 1, content)));
		DocumentLinkParams params = new DocumentLinkParams(new TextDocumentIdentifier(docUri));
		return service.documentLink(params).get();
	}

	// UC-LC-9
	// The target file EXISTS (so an unescaped invocation would be a link); only the
	// backslash escape must make it invisible.
	@Test
	void testEscapedMacroProducesNoDocumentLink() throws Exception {
		Files.writeString(tempDir.resolve("missing.adoc"), "= x\n");
		assertEquals(0, getLinks("\\link:missing.adoc[no link]").size());
	}

	@Test
	void testEscapedMacroRendersAsLiteral() throws IOException {
		String out = new AsciidocHtmlRenderer()
				.render("\\link:missing.adoc[no link]", RenderOptions.simple(tempDir));
		assertTrue(out.contains("<p>link:missing.adoc[no link]</p>"), out);
		assertTrue(!out.contains("<a href="), out);
	}

	// UC-LC-9
	// Control: the same invocation without the escape IS a document link (the target
	// file must exist - documentLink only resolves existing files).
	@Test
	void testUnescapedMacroStillProducesDocumentLink() throws Exception {
		Files.writeString(tempDir.resolve("missing.adoc"), "= x\n");
		List<DocumentLink> links = getLinks("link:missing.adoc[no link]");
		assertEquals(1, links.size());
	}
}