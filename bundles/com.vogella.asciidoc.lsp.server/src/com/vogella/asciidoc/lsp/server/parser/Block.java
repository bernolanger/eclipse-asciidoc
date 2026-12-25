package com.vogella.asciidoc.lsp.server.parser;

import java.util.List;

/**
 * Immutable block tree built once by {@link SharedParser}. The HTML renderer walks it and,
 * from increment 3 on, the document model derives headings/anchors/macros from it instead of
 * re-scanning. Block-start decisions live once in the rule table of {@link SharedParser};
 * consumers never re-declare syntax knowledge.
 *
 * <p>Blocks carry raw (un-substituted, un-escaped) content; substitution and escaping happen
 * while the renderer walks the tree, so attribute entries keep affecting exactly the blocks
 * that follow them - as before the split.
 */
public sealed interface Block {

	/** {@code '''} - renders as {@code <hr>}. */
	record ThematicBreak() implements Block {
	}

	/** {@code :name: value} - applied to the renderer attribute map while walking. */
	record AttributeEntry(String name, String value, boolean unset) implements Block {
	}

	/** {@code toc::[]} placement marker. */
	record TocMacro() implements Block {
	}

	record Heading(int level, String title, String id, boolean section) implements Block {
	}

	/** Fenced listing ({@code ----}); {@code diagram} is "plantuml"/"mermaid" or null. */
	record Listing(String title, String id, String diagram, String lang, List<String> lines) implements Block {
	}

	/** Open block ({@code ....}); {@code diagram} as in {@link Listing}. */
	record Literal(String title, String id, String diagram, List<String> lines) implements Block {
	}

	/** {@code ====} - renders as example or (with admonition style) admonition. */
	record Example(String title, String style, BlockTree content) implements Block {
	}

	/** {@code ****} sidebar. */
	record Sidebar(String title, BlockTree content) implements Block {
	}

	/** {@code ____} quote. */
	record Quote(String title, BlockTree content) implements Block {
	}

	/** {@code |===} - {@code lines} are the raw source lines, cells flow by column count. */
	record Table(String title, String rawAttrs, List<String> lines) implements Block {
	}

	/** {@code NOTE: text} paragraph; {@code lines[0]} is the text after the marker. */
	record AdmonitionParagraph(String type, List<String> lines) implements Block {
	}

	record Image(String target, String alt, String width, String title) implements Block {
	}

	/** Resolved include; {@code error} != null means the include could not be resolved. */
	record Include(BlockTree included, IncludeError error, String target) implements Block {
	}

	enum IncludeError {
		CYCLE_OR_DEPTH_LIMIT,
		NOT_FOUND
	}

	/** {@code <ul>} / {@code <ol>} with items; nesting and wrapped text stay in source order. */
	record ListBlock(String tag, List<Item> items) implements Block {
	}

	/** List item; {@code tails} keeps nested lists and wrapped text in source order. */
	record Item(String text, Checkbox checkbox, List<Tail> tails) {
	}

	enum Checkbox {
		NONE,
		CHECKED,
		UNCHECKED
	}

	/** Source-ordered tail of a list item: nested list or wrapped continuation text. */
	sealed interface Tail permits TailNested, TailWrapped {
	}

	/** A nested {@link ListBlock} or {@link Dlist} - a deeper marker line that also matches the
	 * description-list pattern is parsed as a description list, exactly as before. */
	record TailNested(Block list) implements Tail {
	}

	record TailWrapped(String text) implements Tail {
	}

	/** Description list ({@code term:: definition}). */
	record Dlist(List<DlEntry> entries) implements Block {
	}

	record DlEntry(String term, String definition) {
	}

	record Paragraph(String title, List<String> lines) implements Block {
	}
}