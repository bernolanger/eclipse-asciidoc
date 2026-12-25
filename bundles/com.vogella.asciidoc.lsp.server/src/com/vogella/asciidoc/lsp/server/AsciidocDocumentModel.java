package com.vogella.asciidoc.lsp.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.vogella.asciidoc.lsp.server.parser.Block;
import com.vogella.asciidoc.lsp.server.parser.BlockTree;
import com.vogella.asciidoc.lsp.server.parser.InlineNode;
import com.vogella.asciidoc.lsp.server.parser.InlineTokenizer;
import com.vogella.asciidoc.lsp.server.parser.SharedParser;

public class AsciidocDocumentModel {

	public static class DocumentLine {
		public final int line;
		public final String text;

		protected DocumentLine(int line, String text) {
			this.line = line;
			this.text = text;
		}
	}

	public static class Heading {
		public final int level;
		public final String title;
		public final String id;
		public final int line;
		
		public Heading(int level, String title, String explicitId, int line) {
			this.level = level;
			this.title = title;
			this.line = line;
			if (explicitId != null && !explicitId.isEmpty()) {
				this.id = explicitId;
			} else {
				String lower = title.toLowerCase();
				String replaced = lower.replaceAll("[^a-z0-9]+", "_");
				replaced = replaced.replaceAll("^_+", "").replaceAll("_+$", "");
				this.id = "_" + replaced;
			}
		}
	}

	public static class Anchor {
		public final String id;
		public final int line;
		
		public Anchor(String id, int line) {
			this.id = id;
			this.line = line;
		}
	}
	
	public static class Macro {
		public final String type;
		public final String target;
		public final String attributes;
		public final int line;
		public final int startChar;
		public final int endChar;
		
		public Macro(String type, String target, String attributes, int line, int startChar, int endChar) {
			this.type = type;
			this.target = target;
			this.attributes = attributes;
			this.line = line;
			this.startChar = startChar;
			this.endChar = endChar;
		}
	}
	
	public static class BlockRange {
		public final String delimiter;
		public final int startLine;
		public int endLine;
		
		public BlockRange(String delimiter, int startLine) {
			this.delimiter = delimiter;
			this.startLine = startLine;
			this.endLine = -1;
		}
	}

	private final List<DocumentLine> lines = new ArrayList<>();
	private final String text;

	private final List<Heading> headings = new ArrayList<>();
	private final List<Anchor> anchors = new ArrayList<>();
	private final Map<String, String> attributes = new HashMap<>();
	private final List<Macro> macros = new ArrayList<>();
	private final List<BlockRange> blocks = new ArrayList<>();

	public AsciidocDocumentModel(String text) {
		this.text = text;
		try (Reader r = new StringReader(text); BufferedReader reader = new BufferedReader(r)) {
			String lineText;
			int lineNumber = 0;
			while ((lineText = reader.readLine()) != null) {
				lines.add(new DocumentLine(lineNumber++, lineText));
			}
		} catch (IOException e) {
			e.printStackTrace();
		}
		deriveFromTree(SharedParser.parseUnresolved(text));
	}

	/**
	 * Headings, anchors, attributes and block ranges come from the shared parser tree -
	 * the model never re-declares block syntax. Only top-level blocks are walked: content
	 * inside examples/sidebars/quotes/includes was never scanned by the old line-based
	 * model either. Macro discovery stays a per-line regex over the lines that are not
	 * inside a delimited block (token spans replace it in increment 4).
	 */
	private void deriveFromTree(BlockTree tree) {
		boolean[] opaque = new boolean[lines.size()];
		String lastAnchorId = null;
		int lastAnchorLine = -1;

		for (Block block : tree.blocks()) {
			switch (block) {
			case Block.Anchor anchor -> {
				anchors.add(new Anchor(anchor.id(), anchor.startLine()));
				lastAnchorId = anchor.id();
				lastAnchorLine = anchor.startLine();
			}
			case Block.Heading heading -> {
				// The old model took the id from the anchor line directly above the heading;
				// a parser pending id could be stale (attribute entries in between do not
				// clear it), so adjacency decides, not heading.id().
				String explicitId = (lastAnchorLine == heading.startLine() - 1) ? lastAnchorId : null;
				headings.add(new Heading(heading.level(), heading.title(), explicitId, heading.startLine()));
			}
			case Block.AttributeEntry entry -> {
				if (!entry.unset()) {
					attributes.put(entry.name(), entry.value());
				}
			}
			case Block.Listing b -> addBlock("-", b.startLine(), b.endLine(), opaque);
			case Block.Literal b -> addBlock(".", b.startLine(), b.endLine(), opaque);
			case Block.Example b -> addBlock("=", b.startLine(), b.endLine(), opaque);
			case Block.Sidebar b -> addBlock("*", b.startLine(), b.endLine(), opaque);
			case Block.Quote b -> addBlock("_", b.startLine(), b.endLine(), opaque);
			case Block.Table b -> addBlock("|", b.startLine(), b.endLine(), opaque);
			case Block.Comment b -> addBlock("/", b.startLine(), b.endLine(), opaque);
			default -> {
			}
			}
		}

		for (int n = 0; n < lines.size(); n++) {
			if (opaque[n])
				continue;
			collectMacros(InlineTokenizer.tokenize(lines.get(n).text, attributes), n);
		}
	}

	/**
	 * Macro discovery runs the same inline tokenizer as the renderer, so what the LSP
	 * sees and what the preview shows stay in sync (UC-LC-9: backslash-escaped macro
	 * invocations are literals and never collected). Macros whose target is synthetic
	 * (an inserted attribute value) carry no source span and stay invisible, as before.
	 */
	private void collectMacros(List<InlineNode> nodes, int line) {
		for (InlineNode node : nodes) {
			if (node instanceof InlineNode.Markup markup) {
				collectMacros(markup.children(), line);
			} else if (node instanceof InlineNode.Macro macro) {
				if (macro.srcStart() < 0) {
					continue;
				}
				String target = InlineTokenizer.plainText(macro.target());
				String label = InlineTokenizer.plainText(macro.label());
				switch (macro.kind()) {
				case URL -> macros.add(new Macro("link", target, "", line, macro.srcStart(), macro.srcEnd()));
				case LINK -> macros.add(new Macro("link", target, label, line, macro.srcStart(), macro.srcEnd()));
				case XREF, ANCHOR -> macros.add(new Macro("xref", target, label, line, macro.srcStart(), macro.srcEnd()));
				case IMAGE -> macros.add(new Macro("image", target, label, line, macro.srcStart(), macro.srcEnd()));
				case INCLUDE -> macros.add(new Macro("include", target, label, line, macro.srcStart(), macro.srcEnd()));
				case KBD, BTN, MENU, FOOTNOTE -> {
					// footnotes are not LSP macros (no link/xref semantics)
				}
				}
			}
		}
	}

	/**
	 * The parser counts splitLines()-based lines, which has one phantom trailing entry
	 * for text ending in a newline that readLine() does not produce - ranges are clamped
	 * to the real line count so an unclosed block at EOF agrees with the old
	 * {@code endLine = lineNumber - 1} behaviour instead of writing out of bounds.
	 */
	private void addBlock(String delimiter, int startLine, int endLine, boolean[] opaque) {
		int start = Math.min(startLine, lines.size() - 1);
		int end = Math.min(endLine, lines.size() - 1);
		if (start < 0 || start > end)
			return;
		for (int n = start; n <= end; n++) {
			opaque[n] = true;
		}
		BlockRange range = new BlockRange(delimiter, start);
		range.endLine = end;
		blocks.add(range);
	}

	public String getText() { return text; }
	public String getLineContent(int lineNumber) {
		if (lineNumber < 0 || lineNumber >= lines.size()) return null;
		return lines.get(lineNumber).text;
	}
	public List<DocumentLine> getResolvedLines() { return Collections.unmodifiableList(this.lines); }
	public List<String> getLines() {
		List<String> result = new ArrayList<>();
		for (DocumentLine line : lines) result.add(line.text);
		return Collections.unmodifiableList(result);
	}
	
	public List<Heading> getHeadings() { return Collections.unmodifiableList(headings); }
	public List<Anchor> getAnchors() { return Collections.unmodifiableList(anchors); }
	public Map<String, String> getAttributes() { return Collections.unmodifiableMap(attributes); }
	public List<Macro> getMacros() { return Collections.unmodifiableList(macros); }
	public List<BlockRange> getBlocks() { return Collections.unmodifiableList(blocks); }
}