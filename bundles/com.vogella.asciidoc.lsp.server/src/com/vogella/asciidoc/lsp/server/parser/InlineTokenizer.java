package com.vogella.asciidoc.lsp.server.parser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Function;

/**
 * Inline substitution pipeline (increment 4b): passthroughs, escapes, quotes, attribute
 * references, replacements and macros - in spec order, once, shared by the HTML renderer and
 * the document model. {@link #tokenize(String, Map)} returns the final {@link InlineNode}
 * tree; the renderer serializes it, the model reads macro target spans from it.
 *
 * R-LC-8: tokenize never throws - unclosed passthroughs, stray backslashes and unknown
 * constructs degrade to literal text; an internal error falls back to a single raw node.
 */
public final class InlineTokenizer {

	/** Placeholder for an extracted passthrough span in the working view. */
	public static final char PASSTHROUGH_MARK = '\u0008';

	/** Placeholder for an extracted backslash escape in the working view. */
	public static final char ESCAPE_MARK = '\u0009';

	/**
	 * Characters a backslash can disable the interpretation of (R-LC-1). Letters are
	 * deliberately NOT escapable so Windows paths like C:\path survive untouched.
	 */
	private static final String ESCAPABLE = "+*_`#^~{<>=-.('";

	private static final Pattern PASS_MACRO = Pattern.compile("pass:([A-Za-z,]*)\\[([^\\]]*)\\]");

	public enum Level {
		/** {@code +++text+++} and {@code pass:[]}: content is passed through as-is. */
		RAW,
		/** {@code +text+} and {@code ++text++}: only &lt;, &gt; and &amp; are escaped. */
		CHARACTER_DATA
	}

	/** Quote rules: the eight regexes of the old renderer chain, in their old order. */
	private record QuoteRule(Pattern pattern, String tag, String delimiter) {
	}

	private static final List<QuoteRule> QUOTE_RULES = List.of(
			new QuoteRule(Pattern.compile("\\*\\*(.+?)\\*\\*"), "strong", "**"),
			// UNICODE_CHARACTER_CLASS: the constrained rules must treat é etc. as word
			// characters (AsciiDoc/TCK word boundary), like the old-chain \w but Unicode-aware.
			new QuoteRule(Pattern.compile("(?<![\\w*])\\*(\\S(?:.*?\\S)?)\\*(?![\\w*])",
					Pattern.UNICODE_CHARACTER_CLASS), "strong", "*"),
			new QuoteRule(Pattern.compile("__(.+?)__"), "em", "__"),
			new QuoteRule(Pattern.compile("(?<![\\w_])_(\\S(?:.*?\\S)?)_(?![\\w_])",
					Pattern.UNICODE_CHARACTER_CLASS), "em", "_"),
			new QuoteRule(Pattern.compile("`(.+?)`"), "code", "`"),
			new QuoteRule(Pattern.compile("#(.+?)#"), "mark", "#"),
			new QuoteRule(Pattern.compile("\\^(.+?)\\^"), "sup", "^"),
			new QuoteRule(Pattern.compile("~(.+?)~"), "sub", "~"));

	private static final Pattern ATTR_REF = Pattern.compile("\\{([A-Za-z0-9_][A-Za-z0-9_-]*)\\}");

	/**
	 * Replacements (R-LC-4) in Asciidoctor-oracle order: (C)/(R)/(TM), em-dash variants,
	 * ellipsis, arrows, then the typographic apostrophe. They run on escaped text, so the
	 * arrow patterns also carry the entity forms.
	 */
	private record ReplacementRule(Pattern pattern, String template) {
	}

	private static final List<ReplacementRule> REPLACEMENTS = List.of(
			new ReplacementRule(Pattern.compile("\\(C\\)"), "\u00a9"),
			new ReplacementRule(Pattern.compile("\\(R\\)"), "\u00ae"),
			new ReplacementRule(Pattern.compile("\\(TM\\)"), "\u2122"),
			new ReplacementRule(Pattern.compile("(^|\\\\| )--( |\n|$)"), "\u2009\u2014\u2009"),
			new ReplacementRule(Pattern.compile("(\\w)--(?=\\w)"), "$1\u2014\u200b"),
			new ReplacementRule(Pattern.compile("(\\w)--$"), "$1\u2014\u200b"),
			new ReplacementRule(Pattern.compile("^--(\\w)"), "\u2014\u200b$1"),
			new ReplacementRule(Pattern.compile("\\.\\.\\."), "\u2026\u200b"),
			new ReplacementRule(Pattern.compile("(=&gt;|=>)"), "\u21d2"),
			new ReplacementRule(Pattern.compile("(-&gt;|->)"), "\u2192"),
			new ReplacementRule(Pattern.compile("(&lt;-|<-)"), "\u2190"),
			new ReplacementRule(Pattern.compile("(&lt;=|<=)"), "\u21d0"),
			new ReplacementRule(Pattern.compile("(\\w)'(?=\\w)"), "$1\u2019"));

	/**
	 * Macro rules, tried in this order at every scanner position. The URL target is captured
	 * so the model can span it; the character class is kept exactly as in the old chain (the
	 * &amp; alternative keeps query strings alive).
	 */
	private record MacroRule(InlineNode.MacroKind kind, Pattern pattern, int targetGroup, int labelGroup) {
	}

	private static final List<MacroRule> MACRO_RULES = List.of(
			new MacroRule(InlineNode.MacroKind.KBD, Pattern.compile("kbd:\\[(.+?)\\]"), 1, -1),
			new MacroRule(InlineNode.MacroKind.BTN, Pattern.compile("btn:\\[(.+?)\\]"), 1, -1),
			new MacroRule(InlineNode.MacroKind.MENU, Pattern.compile("menu:(.+?)\\[(.+?)\\]"), 1, 2),
			// R-LC-5: the id group may be empty (anonymous footnote); an empty target slice
			// is handled by applyMacro, an empty label means the reference form footnote:id[].
			new MacroRule(InlineNode.MacroKind.FOOTNOTE, Pattern.compile("footnote:([A-Za-z0-9_-]*)\\[(.*?)\\]"), 1,
					2),
			new MacroRule(InlineNode.MacroKind.LINK, Pattern.compile("link::?([^\\[]+)\\[(.*?)\\]"), 1, 2),
			new MacroRule(InlineNode.MacroKind.XREF, Pattern.compile("xref::?([^\\[]+)\\[(.*?)\\]"), 1, 2),
			new MacroRule(InlineNode.MacroKind.IMAGE, Pattern.compile("image::?([^\\[]+)\\[(.*?)\\]"), 1, 2),
			new MacroRule(InlineNode.MacroKind.INCLUDE, Pattern.compile("include::?([^\\[]+)\\[(.*?)\\]"), 1, 2),
			new MacroRule(InlineNode.MacroKind.ANCHOR, Pattern.compile("&lt;&lt;([^,&]+)(?:,(.*?))?&gt;&gt;"), 1, 2),
			new MacroRule(InlineNode.MacroKind.URL,
					Pattern.compile("((?:https?)://(?:[\\w\\./\\-?=#]|&amp;)+)(?:\\[(.*?)\\])?"), 1, 2));

	private InlineTokenizer() {
	}
	/**
	 * Runs the full inline substitution pipeline (R-LC-1..4) and returns the final node tree.
	 * Never throws (R-LC-8): any internal failure degrades to a single raw node.
	 */
	public static List<InlineNode> tokenize(String s, Map<String, String> attributes) {
		try {
			Working w = new Working(stageOne(s));
			quoteStage(w);
			attributeRefStage(w, attributes);
			replacementStage(w);
			macroStage(w);
			return List.copyOf(w.nodes);
		} catch (RuntimeException e) {
			return List.of(new InlineNode.Raw(s, 0, s.length()));
		}
	}

	/**
	 * Stage 1: passthrough extraction (R-LC-2) and backslash escapes (R-LC-1), plus escaped
	 * macro invocations (UC-LC-9). Mirrors the increment-4a scanner.
	 */
	private static List<InlineNode> stageOne(String s) {
		List<InlineNode> nodes = new ArrayList<>();
		StringBuilder raw = new StringBuilder();
		int rawStart = 0;
		int i = 0;
		int n = s.length();
		while (i < n) {
			char c = s.charAt(i);
			if (c == '\\' && i + 1 < n) {
				char next = s.charAt(i + 1);
				if (next == '\\' || ESCAPABLE.indexOf(next) >= 0) {
					flush(nodes, raw, rawStart, i);
					nodes.add(new InlineNode.Literal(String.valueOf(next)));
					i += 2;
					rawStart = i;
					continue;
				}
				int macroEnd = escapedMacroEnd(s, i + 1);
				if (macroEnd > 0) {
					flush(nodes, raw, rawStart, i);
					nodes.add(new InlineNode.Literal(s.substring(i + 1, macroEnd)));
					i = macroEnd;
					rawStart = i;
					continue;
				}
			} else if (c == '+') {
				InlineNode.Passthrough pt = readPlusPassthrough(s, i);
				if (pt != null) {
					flush(nodes, raw, rawStart, i);
					nodes.add(pt);
					i = pt.srcEnd();
					rawStart = i;
					continue;
				}
			} else if (c == 'p' && s.startsWith("pass:", i)
					&& (i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1)))) {
				Matcher m = PASS_MACRO.matcher(s);
				m.region(i, n);
				if (m.lookingAt()) {
					flush(nodes, raw, rawStart, i);
					nodes.add(new InlineNode.Passthrough(Level.RAW, m.group(1), m.group(2), i, m.end()));
					i = m.end();
					rawStart = i;
					continue;
				}
			}
			raw.append(c);
			i++;
		}
		flush(nodes, raw, rawStart, n);
		return nodes;
	}

	private static void flush(List<InlineNode> nodes, StringBuilder raw, int rawStart, int upTo) {
		if (raw.length() > 0) {
			nodes.add(new InlineNode.Raw(raw.toString(), rawStart, upTo));
			raw.setLength(0);
		}
	}

	/** Reads {@code +++}, {@code ++} or {@code +} at {@code i}; returns null if unclosed. */
	private static InlineNode.Passthrough readPlusPassthrough(String s, int i) {
		if (s.startsWith("+++", i)) {
			int close = s.indexOf("+++", i + 3);
			if (close >= 0) {
				return new InlineNode.Passthrough(Level.RAW, "", s.substring(i + 3, close), i, close + 3);
			}
		}
		if (s.startsWith("++", i)) {
			int close = s.indexOf("++", i + 2);
			if (close >= 0) {
				return new InlineNode.Passthrough(Level.CHARACTER_DATA, "", s.substring(i + 2, close), i, close + 2);
			}
		}
		int close = s.indexOf('+', i + 1);
		if (close >= 0) {
			return new InlineNode.Passthrough(Level.CHARACTER_DATA, "", s.substring(i + 1, close), i, close + 1);
		}
		return null;
	}

	/**
	 * End offset of a backslash-escaped macro invocation (UC-LC-9) starting at {@code i}, or
	 * -1. URL and anchor have no backslash form and stay matchable.
	 */
	private static int escapedMacroEnd(String s, int i) {
		int n = s.length();
		for (MacroRule rule : MACRO_RULES) {
			if (rule.kind() == InlineNode.MacroKind.URL || rule.kind() == InlineNode.MacroKind.ANCHOR) {
				continue;
			}
			Matcher m = rule.pattern().matcher(s);
			m.region(i, n);
			if (m.lookingAt()) {
				return m.end();
			}
		}
		return -1;
	}
	/**
	 * Mutable working state for the substitution stages: the node list produced so far, the
	 * flattened "view" the stages match against (Raw -> escaped text, Literal and
	 * Passthrough -> one mark character each, Markup -> its tags around the children,
	 * Macro -> nothing), and charSrc mapping every view character back to its source offset
	 * (-1 = synthetic). Stages collect their matches on the view first and apply them
	 * right-to-left, mirroring the old replaceAll chain.
	 */
	private static final class Working {

		final List<InlineNode> nodes;
		String view;
		int[] charSrc;

		Working(List<InlineNode> nodes) {
			this.nodes = nodes;
			rebuild();
		}

		void rebuild() {
			int total = 0;
			for (InlineNode node : nodes) {
				total += viewLen(node);
			}
			StringBuilder sb = new StringBuilder(total);
			int[] srcs = new int[total];
			appendView(nodes, 0, sb, srcs);
			view = sb.toString();
			charSrc = srcs;
		}

		private static int appendView(List<InlineNode> list, int o, StringBuilder sb, int[] srcs) {
			for (InlineNode node : list) {
				if (node instanceof InlineNode.Raw rawNode) {
					for (int j = 0; j < rawNode.text().length(); j++) {
						char c = rawNode.text().charAt(j);
						sb.append(entityFor(c));
						int el = escapeCharLen(c);
						for (int t = 0; t < el; t++) {
							srcs[o + t] = rawNode.srcStart() + j;
						}
						o += el;
					}
				} else if (node instanceof InlineNode.Markup markup) {
					o = appendChars(openTag(markup.tag()), o, sb, srcs);
					o = appendView(markup.children(), o, sb, srcs);
					o = appendChars(closeTag(markup.tag()), o, sb, srcs);
				} else if (node instanceof InlineNode.Literal) {
					sb.append(ESCAPE_MARK);
					srcs[o++] = -1;
				} else if (node instanceof InlineNode.Passthrough) {
					sb.append(PASSTHROUGH_MARK);
					srcs[o++] = -1;
				}
				// Macro nodes carry no view characters: the renderer serializes them.
			}
			return o;
		}

		private static int appendChars(String chars, int o, StringBuilder sb, int[] srcs) {
			for (int i = 0; i < chars.length(); i++) {
				sb.append(chars.charAt(i));
				srcs[o + i] = -1;
			}
			return o + chars.length();
		}

		static int viewLen(InlineNode node) {
			if (node instanceof InlineNode.Raw raw) {
				int len = 0;
				for (int j = 0; j < raw.text().length(); j++) {
					len += escapeCharLen(raw.text().charAt(j));
				}
				return len;
			}
			if (node instanceof InlineNode.Markup markup) {
				int len = openLen(markup.tag()) + closeLen(markup.tag());
				for (InlineNode child : markup.children()) {
					len += viewLen(child);
				}
				return len;
			}
			if (node instanceof InlineNode.Literal || node instanceof InlineNode.Passthrough) {
				return 1;
			}
			return 0;
		}

		static String openTag(String tag) {
			return "<" + tag + ">";
		}

		static String closeTag(String tag) {
			return "</" + tag + ">";
		}

		static int openLen(String tag) {
			return tag.length() + 2;
		}

		static int closeLen(String tag) {
			return tag.length() + 3;
		}

		static int escapeCharLen(char c) {
			return switch (c) {
			case '&' -> 5;
			case '<', '>' -> 4;
			case '"' -> 6;
			default -> 1;
			};
		}

		static String entityFor(char c) {
			return switch (c) {
			case '&' -> "&amp;";
			case '<' -> "&lt;";
			case '>' -> "&gt;";
			case '"' -> "&quot;";
			default -> String.valueOf(c);
			};
		}
		/**
		 * Ensures a node boundary at global view offset {@code pos}: splits Raw nodes (never
		 * inside an HTML entity) and descends into Markup children. Returns false when the
		 * position cannot be represented as a boundary; callers then skip the match.
		 */
		static boolean splitAt(List<InlineNode> list, int base, int pos) {
			int off = 0;
			for (int i = 0; i < list.size(); i++) {
				InlineNode node = list.get(i);
				int len = viewLen(node);
				if (pos <= base + off) {
					return pos == base + off;
				}
				if (pos < base + off + len) {
					if (node instanceof InlineNode.Raw raw) {
						return splitRaw(list, i, raw, pos - (base + off));
					}
					if (node instanceof InlineNode.Markup markup) {
						int childrenBase = base + off + openLen(markup.tag());
						return pos < childrenBase ? false : splitAt(markup.children(), childrenBase, pos);
					}
					return false; // Literal / Passthrough: one opaque mark character
				}
				off += len;
			}
			return pos == base + off;
		}

		private static boolean splitRaw(List<InlineNode> list, int i, InlineNode.Raw raw, int k) {
			int acc = 0;
			for (int j = 0; j < raw.text().length(); j++) {
				acc += escapeCharLen(raw.text().charAt(j));
				if (acc == k) {
					list.set(i, new InlineNode.Raw(raw.text().substring(0, j + 1), raw.srcStart(), raw.srcStart() + j + 1));
					list.add(i + 1,
							new InlineNode.Raw(raw.text().substring(j + 1), raw.srcStart() + j + 1, raw.srcEnd()));
					return true;
				}
				if (acc > k) {
					return false; // mid-entity: the boundary is not representable
				}
			}
			return false;
		}

		/**
		 * Replaces the nodes covering view range [from, to) with {@code build}'s result.
		 * {@code build} receives the covered nodes (mutable list) so callers can wrap them
		 * (quotes), swap them (attribute values, replacements) or drop them (macros).
		 * Returns false when the range is not representable as whole nodes; such matches are
		 * skipped (graceful degradation, R-LC-8).
		 */
		static boolean replaceRange(List<InlineNode> list, int base, int from, int to,
				Function<List<InlineNode>, List<InlineNode>> build) {
			if (!splitAt(list, base, from) || !splitAt(list, base, to)) {
				return false;
			}
			int off = 0;
			int start = -1;
			for (int i = 0; i < list.size(); i++) {
				InlineNode node = list.get(i);
				int len = viewLen(node);
				if (start < 0 && len > 0 && base + off == from) {
					start = i;
				}
				if (start >= 0 && len > 0 && base + off + len == to) {
					List<InlineNode> covered = new ArrayList<>(list.subList(start, i + 1));
					list.subList(start, i + 1).clear();
					list.addAll(start, build.apply(covered));
					return true;
				}
				off += len;
			}
			// No top-level alignment: the range may start inside Markup children.
			off = 0;
			for (InlineNode node : list) {
				int len = viewLen(node);
				if (node instanceof InlineNode.Markup markup && base + off < from && from < base + off + len) {
					return replaceRange(markup.children(), base + off + openLen(markup.tag()), from, to, build);
				}
				off += len;
			}
			return false;
		}

		/** The nodes covering view range [from, to), or null; leaves the list unchanged. */
		static List<InlineNode> sliceOf(List<InlineNode> list, int base, int from, int to) {
			List<List<InlineNode>> holder = new ArrayList<>(1);
			replaceRange(list, base, from, to, covered -> {
				holder.add(covered);
				return covered;
			});
			return holder.isEmpty() ? null : holder.get(0);
		}

		/** Wraps [from, to) in a tag, dropping {@code strip} view characters from head and tail. */
		static boolean wrapInMarkup(List<InlineNode> list, int base, int from, int to, String tag, int strip,
				int srcStart, int srcEnd) {
			return replaceRange(list, base, from, to,
					covered -> List.of(new InlineNode.Markup(tag, quoteChildren(covered, strip), srcStart, srcEnd)));
		}

		/** True when every node of the slice is backed by real source positions. */
		static boolean sourceBacked(List<InlineNode> slice) {
			for (InlineNode node : slice) {
				if (node instanceof InlineNode.Raw raw) {
					if (raw.srcStart() < 0) {
						return false;
					}
				} else if (node instanceof InlineNode.Passthrough passthrough) {
					if (passthrough.srcStart() < 0) {
						return false;
					}
				} else {
					return false; // Literal, Markup or Macro: synthetic
				}
			}
			return true;
		}
	}
	/**
	 * Stage 3: quote markup (R-LC-3). The eight regexes of the old renderer chain, in their
	 * old order, run on the escaped view; matches of one rule are collected before any of
	 * them is applied (replaceAll semantics) and applied right-to-left. The whole match
	 * (delimiters included) is replaced by the tagged content, like the old replaceAll.
	 */
	private static void quoteStage(Working w) {
		for (QuoteRule rule : QUOTE_RULES) {
			int d = rule.delimiter().length();
			Matcher m = rule.pattern().matcher(w.view);
			List<int[]> matches = new ArrayList<>();
			while (m.find()) {
				matches.add(new int[] { m.start(), m.end() });
			}
			// right-to-left: each rebuild only changes offsets at/after the replaced range
			for (int k = matches.size() - 1; k >= 0; k--) {
				int[] span = matches.get(k);
				// Source span of the whole invocation (delimiters included), mapped through the
				// view->source table; a synthetic endpoint degrades the span to -1 (invisible).
				int srcStart = w.charSrc[span[0]];
				int srcEnd = w.charSrc[span[1] - 1] + 1;
				if (srcStart < 0 || srcEnd <= srcStart) {
					srcStart = -1;
					srcEnd = -1;
				}
				if (Working.wrapInMarkup(w.nodes, 0, span[0], span[1], rule.tag(), d, srcStart, srcEnd)) {
					w.rebuild();
				}
			}
		}
	}

	/** Drops {@code d} view characters from the head and tail of a covered quote match. */
	private static List<InlineNode> quoteChildren(List<InlineNode> covered, int d) {
		InlineNode first = covered.get(0);
		InlineNode last = covered.get(covered.size() - 1);
		if (!(first instanceof InlineNode.Raw rf) || !(last instanceof InlineNode.Raw rl) || rf.text().length() < d
				|| rl.text().length() < d || (first == last && rf.text().length() < 2 * d)) {
			return covered; // delimiter not (fully) in raw text: keep as matched (graceful, R-LC-8)
		}
		List<InlineNode> out = new ArrayList<>(covered);
		if (first == last) {
			out.set(0, new InlineNode.Raw(rf.text().substring(d, rf.text().length() - d), rf.srcStart() + d,
					rf.srcEnd() - d));
			return out;
		}
		out.set(0, new InlineNode.Raw(rf.text().substring(d), rf.srcStart() + d, rf.srcEnd()));
		out.set(out.size() - 1,
				new InlineNode.Raw(rl.text().substring(0, rl.text().length() - d), rl.srcStart(), rl.srcEnd() - d));
		return out;
	}

	/**
	 * Stage 4: attribute references. Known names insert their value as synthetic raw text
	 * (escaped on serialization, like the old chain); unknown names stay literal. Values
	 * inserted here are source-less, so macros formed from them stay invisible to the model.
	 */
	private static void attributeRefStage(Working w, Map<String, String> attributes) {
		if (attributes == null || attributes.isEmpty()) {
			return;
		}
		Matcher m = ATTR_REF.matcher(w.view);
		List<int[]> matches = new ArrayList<>();
		List<String> values = new ArrayList<>();
		while (m.find()) {
			String value = attributes.get(m.group(1));
			if (value != null) {
				matches.add(new int[] { m.start(), m.end() });
				values.add(value);
			}
		}
		for (int k = matches.size() - 1; k >= 0; k--) {
			int[] span = matches.get(k);
			String value = values.get(k);
			if (Working.replaceRange(w.nodes, 0, span[0], span[1],
					covered -> List.of(new InlineNode.Raw(value, -1, -1)))) {
				w.rebuild();
			}
		}
	}

	/** Stage 5: typographic replacements (R-LC-4), in oracle order, on escaped text. */
	private static void replacementStage(Working w) {
		for (ReplacementRule rule : REPLACEMENTS) {
			Matcher m = rule.pattern().matcher(w.view);
			List<int[]> matches = new ArrayList<>();
			List<String> repls = new ArrayList<>();
			while (m.find()) {
				String replacement = rule.template().contains("$1")
						? rule.template().replace("$1", m.group(1) == null ? "" : m.group(1))
						: rule.template();
				matches.add(new int[] { m.start(), m.end() });
				repls.add(replacement);
			}
			for (int k = matches.size() - 1; k >= 0; k--) {
				int[] span = matches.get(k);
				String replacement = repls.get(k);
				if (Working.replaceRange(w.nodes, 0, span[0], span[1],
						covered -> List.of(new InlineNode.Raw(replacement, -1, -1)))) {
					w.rebuild();
				}
			}
		}
	}

	/**
	 * Stage 6: macros. Each rule runs across the whole view in rule order (old replaceAll
	 * chain semantics), matches applied right-to-left; a Macro node carries no view
	 * characters, the renderer serializes it.
	 */
	private static void macroStage(Working w) {
		for (MacroRule rule : MACRO_RULES) {
			Matcher m = rule.pattern().matcher(w.view);
			List<int[]> matches = new ArrayList<>();
			while (m.find()) {
				matches.add(new int[] { m.start(), m.end() });
			}
			for (int k = matches.size() - 1; k >= 0; k--) {
				int[] span = matches.get(k);
				if (applyMacro(w, rule, w.view, span[0], span[1])) {
					w.rebuild();
				}
			}
		}
	}

	private static boolean applyMacro(Working w, MacroRule rule, String view, int start, int end) {
		Matcher m = rule.pattern().matcher(view);
		m.region(start, end);
		if (!m.matches()) {
			return false;
		}
		int ts = m.start(rule.targetGroup());
		int te = m.end(rule.targetGroup());
		// An empty target group (anonymous footnote) is a valid empty slice, not a failure.
		List<InlineNode> target = ts == te ? List.of() : Working.sliceOf(w.nodes, 0, ts, te);
		if (target == null) {
			return false; // target not representable: leave the text as it is
		}
		List<InlineNode> label = List.of();
		if (rule.labelGroup() > 0 && m.group(rule.labelGroup()) != null && !m.group(rule.labelGroup()).isEmpty()) {
			List<InlineNode> labelSlice = Working.sliceOf(w.nodes, 0, m.start(rule.labelGroup()),
					m.end(rule.labelGroup()));
			if (labelSlice == null) {
				return false;
			}
			label = labelSlice;
		}
		int srcStart = -1;
		int srcEnd = -1;
		// Footnotes are not LSP macros (no document-link semantics), and an empty target
		// group has no span to report.
		if (rule.kind() != InlineNode.MacroKind.FOOTNOTE && ts < te && Working.sourceBacked(target)) {
			srcStart = w.charSrc[ts];
			srcEnd = w.charSrc[te - 1] + 1;
		}
		InlineNode.Macro macro = new InlineNode.Macro(rule.kind(), target, label, view.substring(start, end), srcStart,
				srcEnd);
		return Working.replaceRange(w.nodes, 0, start, end, covered -> List.of(macro));
	}
	/** Escapes &lt;, &gt;, &amp; and " as HTML entities; everything else passes through. */
	public static String escape(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			sb.append(Working.entityFor(s.charAt(i)));
		}
		return sb.toString();
	}

	/** Escapes only &lt;, &gt; and &amp; (character data, R-LC-2); quotes stay untouched. */
	public static String escapeCharacterData(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
			case '&' -> sb.append("&amp;");
			case '<' -> sb.append("&lt;");
			case '>' -> sb.append("&gt;");
			default -> sb.append(c);
			}
		}
		return sb.toString();
	}

	/** Runs the quote stage alone on a plain string (pass:subs[q] support). */
	public static String applyQuotes(String s) {
		Working w = workingOf(s);
		quoteStage(w);
		return serializeSimple(w.nodes);
	}

	/** Runs the attribute-reference stage alone (pass:subs[a] support). */
	public static String applyAttributeRefs(String s, Map<String, String> attributes) {
		Working w = workingOf(s);
		attributeRefStage(w, attributes);
		return serializeSimple(w.nodes);
	}

	/** Runs the replacement stage alone (pass:subs[r] support). */
	public static String applyReplacements(String s) {
		Working w = workingOf(s);
		replacementStage(w);
		return serializeSimple(w.nodes);
	}

	/** Runs only the macro scanner on a plain string (pass:subs[m] support). */
	public static List<InlineNode> tokenizeMacros(String s) {
		List<InlineNode> nodes = new ArrayList<>();
		nodes.add(new InlineNode.Raw(s, -1, -1));
		Working w = new Working(nodes);
		macroStage(w);
		return List.copyOf(w.nodes);
	}

	/** The plain source text of a node list (tags dropped, macros reduced to their target). */
	public static String plainText(List<InlineNode> nodes) {
		StringBuilder sb = new StringBuilder();
		for (InlineNode node : nodes) {
			if (node instanceof InlineNode.Raw raw) {
				sb.append(raw.text());
			} else if (node instanceof InlineNode.Literal literal) {
				sb.append(literal.text());
			} else if (node instanceof InlineNode.Markup markup) {
				sb.append(plainText(markup.children()));
			} else if (node instanceof InlineNode.Passthrough passthrough) {
				sb.append(passthrough.content());
			} else if (node instanceof InlineNode.Macro macro) {
				sb.append(plainText(macro.target()));
			}
		}
		return sb.toString();
	}

	private static Working workingOf(String s) {
		List<InlineNode> nodes = new ArrayList<>();
		nodes.add(new InlineNode.Raw(s, -1, -1));
		return new Working(nodes);
	}

	/** Total serialization for helper-stage results (no macro rendering involved). */
	private static String serializeSimple(List<InlineNode> nodes) {
		StringBuilder sb = new StringBuilder();
		for (InlineNode node : nodes) {
			if (node instanceof InlineNode.Raw raw) {
				sb.append(escape(raw.text()));
			} else if (node instanceof InlineNode.Literal literal) {
				sb.append(escapeCharacterData(literal.text()));
			} else if (node instanceof InlineNode.Markup markup) {
				sb.append(Working.openTag(markup.tag()));
				sb.append(serializeSimple(markup.children()));
				sb.append(Working.closeTag(markup.tag()));
			} else if (node instanceof InlineNode.Passthrough passthrough) {
				sb.append(passthrough.content());
			} else if (node instanceof InlineNode.Macro macro) {
				sb.append(macro.matched());
			}
		}
		return sb.toString();
	}
}