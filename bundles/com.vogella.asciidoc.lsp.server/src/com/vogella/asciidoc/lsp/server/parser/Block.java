package com.vogella.asciidoc.lsp.server.parser;

import java.util.List;

/**
 * Immutable block tree built once by {@link SharedParser}. The HTML renderer walks it and,
 * from increment 3 on, the document model derives headings/anchors/attributes/block ranges
 * from it instead of re-scanning. Block-start decisions live once in the rule table of
 * {@link SharedParser}; consumers never re-declare syntax knowledge.
 *
 * <p>Blocks carry raw (un-substituted, un-escaped) content; substitution and escaping happen
 * while the renderer walks the tree, so attribute entries keep affecting exactly the blocks
 * that follow them - as before the split.
 *
 * <p>Every block carries its source line range {@code [startLine, endLine]} (inclusive).
 * Line numbers are absolute within the parsed document; nested content (examples, sidebars,
 * quotes) is offset into the parent document. An included tree's line numbers refer to the
 * included document, never to the including one.
 */
public sealed interface Block {

	/** First source line of the block, inclusive. */
	int startLine();

	/** Last source line of the block, inclusive. */
	int endLine();

	/** {@code '''} - renders as {@code <hr>}. */
	record ThematicBreak(int startLine, int endLine) implements Block {
	}

	/**
	 * Whole-line block anchor ({@code [[id]]} or {@code [#id]}). The pending id for the
	 * following block is applied by the parser; this block only makes the anchor visible
	 * to model consumers. Renders nothing.
	 */
	record Anchor(String id, int startLine, int endLine) implements Block {
	}

	/** {@code ////} comment block; renders nothing. */
	record Comment(int startLine, int endLine) implements Block {
	}

	/** {@code :name: value} - applied to the renderer attribute map while walking. */
	record AttributeEntry(String name, String value, boolean unset, int startLine, int endLine) implements Block {
	}

	/** {@code toc::[]} placement marker. */
	record TocMacro(int startLine, int endLine) implements Block {
	}

	record Heading(int level, String title, String id, boolean section, int startLine, int endLine) implements Block {
	}

	/** Fenced listing ({@code ----}); {@code diagram} is "plantuml"/"mermaid" or null. */
	record Listing(String title, String id, String diagram, String lang, List<String> lines, int startLine,
			int endLine) implements Block {
	}

	/** Open block ({@code ....}); {@code diagram} as in {@link Listing}. */
	record Literal(String title, String id, String diagram, List<String> lines, int startLine, int endLine) implements Block {
	}

	/** {@code ====} - renders as example or (with admonition style) admonition. */
	record Example(String title, String style, BlockTree content, int startLine, int endLine) implements Block {
	}

	/** {@code ****} sidebar. */
	record Sidebar(String title, BlockTree content, int startLine, int endLine) implements Block {
	}

	/** {@code ____} quote. */
	record Quote(String title, BlockTree content, int startLine, int endLine) implements Block {
	}

	/** {@code |===} - {@code lines} are the raw source lines, cells flow by column count. */
	record Table(String title, String rawAttrs, List<String> lines, int startLine, int endLine) implements Block {
	}

	/** {@code NOTE: text} paragraph; {@code lines[0]} is the text after the marker. */
	record AdmonitionParagraph(String type, List<String> lines, int startLine, int endLine) implements Block {
	}

	record Image(String target, String alt, String width, String title, int startLine, int endLine) implements Block {
	}

	/** Resolved include; {@code error} != null means the include could not be resolved. */
	record Include(BlockTree included, IncludeError error, String target, int startLine, int endLine) implements Block {
	}

	enum IncludeError {
		CYCLE_OR_DEPTH_LIMIT,
		NOT_FOUND
	}

	/** {@code <ul>} / {@code <ol>} with items; nesting and wrapped text stay in source order. */
	record ListBlock(String tag, List<Item> items, int startLine, int endLine) implements Block {
	}

	/** List item; {@code tails} keeps nested lists and wrapped text in source order. */
	record Item(String text, Checkbox checkbox, List<Tail> tails) {
	}

	enum Checkbox {
		NONE,
		CHECKED,
		UNCHECKED
	}

	/** Source-ordered tail of a list item: nested list, wrapped text or a continuation paragraph. */
	sealed interface Tail permits TailNested, TailWrapped, TailContinuation {
	}

	/** A nested {@link ListBlock} or {@link Dlist} - a deeper marker line that also matches the
	 * description-list pattern is parsed as a description list, exactly as before. */
	record TailNested(Block list) implements Tail {
	}

	record TailWrapped(String text) implements Tail {
	}

	/**
	 * Continuation paragraph attached by a lone {@code +} line after the item (R-LC-6/UC-LC-8):
	 * the non-blank lines following the marker form one paragraph inside the item.
	 */
	record TailContinuation(List<String> lines) implements Tail {
	}

	/** Description list ({@code term:: definition}). */
	record Dlist(List<DlEntry> entries, int startLine, int endLine) implements Block {
	}

	record DlEntry(String term, String definition) {
	}

	record Paragraph(String title, List<String> lines, int startLine, int endLine) implements Block {
	}
}