package com.vogella.asciidoc.lsp.server.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inline substitution pipeline, stage 1 (increment 4a): passthrough extraction (R-LC-2) and
 * backslash escapes (R-LC-1). Quotes, attribute references, replacements and macros stay in
 * the renderer's applyInline chain until increment 4b moves them into this tokenizer.
 *
 * Extracted spans are replaced by placeholder characters (U+0008 passthrough,
 * U+0009 escape) that survive attribute substitution and the renderer's regex chain;
 * {@link Tokenized#restore(String)} puts the rendered pieces back afterwards, each mark
 * consuming the next piece of its list in order of occurrence.
 *
 * R-LC-8: tokenize never throws - an unclosed passthrough or a backslash before a
 * non-escapable character (e.g. the {@code \p} in {@code C:\path}) degrades to literal text.
 */
public final class InlineTokenizer {

	/** Placeholder for an extracted passthrough span. Does not collide with U+0000-U+0007 used by applyInline. */
	public static final char PASSTHROUGH_MARK = '\u0008';

	/** Placeholder for an extracted backslash escape. */
	public static final char ESCAPE_MARK = '\u0009';

	/**
	 * Characters a backslash can disable the interpretation of (R-LC-1): markup, passthrough,
	 * attribute reference and replacement starters. Letters are deliberately NOT escapable so
	 * that Windows paths like C:\path survive untouched. A backslash before a backslash
	 * ({@code \\}) yields one literal backslash; whether it also disables the following
	 * characters (R-LC-1 example {\tt \_\_}) is an open interpretation question - for now the
	 * following characters stay interpretable.
	 */
	private static final String ESCAPABLE = "+*_`#^~{<>=-.('";

	private static final Pattern PASS_MACRO = Pattern.compile("pass:([A-Za-z,]*)\\[([^\\]]*)\\]");

	private InlineTokenizer() {
	}

	public enum Level {
		/** {@code +++text+++} and {@code pass:[]}: content is passed through as-is. */
		RAW,
		/** {@code +text+} and {@code ++text++}: only &lt;, &gt; and &amp; are escaped, nothing else. */
		CHARACTER_DATA
	}

	/** {@code subs} holds the comma-separated substitution list of a {@code pass:} macro (empty = none). */
	public record Passthrough(Level level, String subs, String content) {
	}

	public record Tokenized(String text, List<Passthrough> passthroughs, List<String> escapes) {

		/** Puts passthrough contents and escaped characters back into the rendered HTML. */
		public String restore(String rendered) {
			if (rendered.indexOf(PASSTHROUGH_MARK) < 0 && rendered.indexOf(ESCAPE_MARK) < 0) {
				return rendered;
			}
			List<String> renderedPassthroughs = null;
			StringBuilder sb = new StringBuilder(rendered.length());
			int p = 0;
			int e = 0;
			for (int i = 0; i < rendered.length(); i++) {
				char c = rendered.charAt(i);
				if (c == PASSTHROUGH_MARK) {
					if (renderedPassthroughs == null) {
						renderedPassthroughs = new ArrayList<>(passthroughs.size());
						for (Passthrough pt : passthroughs) {
							renderedPassthroughs.add(renderPassthrough(pt));
						}
					}
					if (p < renderedPassthroughs.size()) {
						sb.append(renderedPassthroughs.get(p++));
					}
				} else if (c == ESCAPE_MARK) {
					if (e < escapes.size()) {
						sb.append(escapeCharacterData(escapes.get(e++)));
					}
				} else {
					sb.append(c);
				}
			}
			return sb.toString();
		}
	}

	/** Extracts passthroughs and escapes from raw inline text, left to right, longest match first. */
	public static Tokenized tokenize(String s) {
		StringBuilder text = new StringBuilder(s.length());
		List<Passthrough> passthroughs = new ArrayList<>();
		List<String> escapes = new ArrayList<>();
		int i = 0;
		int n = s.length();
		while (i < n) {
			char c = s.charAt(i);
			if (c == '\\' && i + 1 < n) {
				char next = s.charAt(i + 1);
				if (next == '\\' || ESCAPABLE.indexOf(next) >= 0) {
					text.append(ESCAPE_MARK);
					escapes.add(String.valueOf(next));
					i += 2;
					continue;
				}
			} else if (c == '+') {
				int consumed = readPlusPassthrough(s, i, passthroughs);
				if (consumed > 0) {
					text.append(PASSTHROUGH_MARK);
					i += consumed;
					continue;
				}
			} else if (c == 'p' && s.startsWith("pass:", i) && (i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1)))) {
				Matcher m = PASS_MACRO.matcher(s);
				m.region(i, n);
				if (m.lookingAt()) {
					passthroughs.add(new Passthrough(Level.RAW, m.group(1), m.group(2)));
					text.append(PASSTHROUGH_MARK);
					i = m.end();
					continue;
				}
			}
			text.append(c);
			i++;
		}
		return new Tokenized(text.toString(), List.copyOf(passthroughs), List.copyOf(escapes));
	}

	/** Reads {@code +++}, {@code ++} or {@code +} at {@code i}; returns consumed length or -1 if unclosed. */
	private static int readPlusPassthrough(String s, int i, List<Passthrough> out) {
		if (s.startsWith("+++", i)) {
			int close = s.indexOf("+++", i + 3);
			if (close >= 0) {
				out.add(new Passthrough(Level.RAW, "", s.substring(i + 3, close)));
				return close + 3 - i;
			}
		}
		if (s.startsWith("++", i)) {
			int close = s.indexOf("++", i + 2);
			if (close >= 0) {
				out.add(new Passthrough(Level.CHARACTER_DATA, "", s.substring(i + 2, close)));
				return close + 2 - i;
			}
		}
		int close = s.indexOf('+', i + 1);
		if (close >= 0) {
			out.add(new Passthrough(Level.CHARACTER_DATA, "", s.substring(i + 1, close)));
			return close + 1 - i;
		}
		return -1;
	}

	/**
	 * Increment 4a renders every passthrough raw; applying the substitution list of
	 * {@code pass:c,q[...]} (R-LC-2) is increment 4b.
	 */
	private static String renderPassthrough(Passthrough pt) {
		return pt.level() == Level.RAW ? pt.content() : escapeCharacterData(pt.content());
	}

	/** Escapes &lt;, &gt; and &amp; only - character data must not escape quotes (R-LC-2). */
	private static String escapeCharacterData(String s) {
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
}