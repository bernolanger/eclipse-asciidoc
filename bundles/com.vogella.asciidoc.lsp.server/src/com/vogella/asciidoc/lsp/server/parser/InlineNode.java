package com.vogella.asciidoc.lsp.server.parser;

import java.util.List;

/**
 * Nodes of the inline substitution pipeline (increment 4b). The tokenizer runs the
 * substitution stages and produces final nodes; the renderer only serializes them.
 * Source offsets (srcStart/srcEnd) let the LSP model map macro targets back to the
 * document; -1 marks synthetic content (inserted attribute values, replacements,
 * markup tags) that has no source position.
 */
public sealed interface InlineNode {

	enum MacroKind {
		URL, LINK, XREF, ANCHOR, IMAGE, INCLUDE, KBD, BTN, MENU, FOOTNOTE
	}

	/** Source text between constructs; {@code text} is the RAW (unescaped) source. */
	record Raw(String text, int srcStart, int srcEnd) implements InlineNode {
	}

	/** Text that survives verbatim: a backslash escape or an escaped macro invocation (UC-LC-9). */
	record Literal(String text) implements InlineNode {
	}

	/**
	 * Quote markup: children wrapped in {@code <tag>...</tag>} (strong/em/code/mark/sup/sub).
	 * srcStart/srcEnd span the full invocation including the delimiters; -1 marks synthetic
	 * content (e.g. markup formed from inserted attribute values), like the other records.
	 */
	record Markup(String tag, List<InlineNode> children, int srcStart, int srcEnd) implements InlineNode {
	}

	/** {@code +++...++}, {@code ++...++}, {@code +...+} or {@code pass:subs[content]} - opaque to later stages. */
	record Passthrough(InlineTokenizer.Level level, String subs, String content, int srcStart, int srcEnd)
			implements InlineNode {
	}

	/**
	 * A macro invocation. Target and label are node slices so escapes/passthroughs inside
	 * macro arguments survive; {@code matched} is the serialized full match (used as-is for
	 * INCLUDE). srcStart/srcEnd span the TARGET group only; all-synthetic (-1) macros are
	 * invisible to the model (e.g. attribute values that expanded into a macro).
	 */
	record Macro(MacroKind kind, List<InlineNode> target, List<InlineNode> label, String matched, int srcStart,
			int srcEnd) implements InlineNode {
	}
}