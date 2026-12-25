package com.vogella.asciidoc.lsp.server.parser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Single owner of block-level syntax knowledge: an ordered rule table decides what a line
 * starts, and the parser turns the text into an immutable {@link BlockTree}. Blocks carry raw
 * text - substitution, escaping and inline formatting happen while the renderer walks the
 * tree, so attribute entries keep affecting exactly the blocks that follow them, as before.
 *
 * <p>{@link #parse(String, RenderOptions)} resolves includes against open documents and the
 * file system; {@link #parseUnresolved(String)} never touches the file system and is meant for
 * consumers that re-parse on every keystroke (the document model).
 */
public final class SharedParser {

	private static final Pattern HEADING = Pattern.compile("^(={1,6})\\s+(.+?)\\s*(=+\\s*)?$");
	private static final Pattern ATTRIBUTE_ENTRY = Pattern.compile("^:(!?)([A-Za-z0-9_][A-Za-z0-9_-]*)(!?):\\s*(.*)$");
	private static final Pattern ANCHOR = Pattern.compile("^\\[\\[([^\\]]+)\\]\\]\\s*$");
	private static final Pattern ID_LINE = Pattern.compile("^\\[#([^\\]]+)\\]\\s*$");
	private static final Pattern ATTR_BLOCK = Pattern.compile("^\\[(.*)\\]\\s*$");
	private static final Pattern LIST_ITEM = Pattern.compile("^(\\*+|-|\\.+)\\s+(.*)$");
	private static final Pattern BLOCK_TITLE = Pattern.compile("^\\.[^\\s.].*$");
	private static final Pattern DLIST_ITEM = Pattern.compile("^(.*?)::\\s+(.*)$");
	private static final Pattern ADMONITION_PARA = Pattern.compile("^(NOTE|TIP|IMPORTANT|WARNING|CAUTION):\\s+(.*)$");
	private static final Pattern BLOCK_IMAGE = Pattern.compile("^image::([^\\[]+)\\[(.*)\\]\\s*$");
	private static final Pattern INCLUDE = Pattern.compile("^include::([^\\[]+)\\[(.*)\\]\\s*$");
	private static final Pattern TOC_MACRO = Pattern.compile("^toc::\\[.*\\]\\s*$");

	private enum BlockKind {
		BLANK, PAGE_BREAK, THEMATIC_BREAK, COMMENT, COMMENT_BLOCK, ATTRIBUTE_ENTRY, TOC_MACRO, ANCHOR, ID_LINE,
		ATTR_BLOCK, BLOCK_TITLE, HEADING, DELIMITED, ADMONITION_PARA, IMAGE, INCLUDE, LIST, PARAGRAPH
	}

	/**
	 * One row of the rule table; the table order is the order of the old if-chain, first match
	 * wins. {@code breaksParagraph} mirrors the old {@code isParagraphBreak} and receives the
	 * line exactly as the old callers passed it (raw while collecting paragraphs, stripped
	 * while scanning lists), which keeps the old whitespace quirks intact.
	 */
	private record Rule(BlockKind kind, Predicate<String> starts, Predicate<String> breaksParagraph) {
	}

	private static final List<Rule> RULES = List.of(
			new Rule(BlockKind.BLANK, line -> line.strip().isEmpty(), line -> false),
			// R-LC-6: only "<<<" is a page break. A lone "+" still BREAKS a paragraph (so it
			// becomes its own literal "<p>+</p>"), but inside a list it is handled as a
			// continuation marker by parseLists before this rule ever sees it.
			new Rule(BlockKind.PAGE_BREAK, line -> line.strip().equals("<<<"), line -> {
				String s = line.strip();
				return s.equals("<<<") || s.equals("+");
			}),
			new Rule(BlockKind.THEMATIC_BREAK, line -> line.strip().equals("'''"),
					line -> line.strip().equals("'''")),
			new Rule(BlockKind.COMMENT, line -> {
				String s = line.strip();
				return s.startsWith("//") && !s.startsWith("////");
			}, line -> line.strip().startsWith("//")),
			new Rule(BlockKind.COMMENT_BLOCK, line -> line.strip().startsWith("////"), line -> false),
			new Rule(BlockKind.ATTRIBUTE_ENTRY, line -> ATTRIBUTE_ENTRY.matcher(line).matches(),
					line -> ATTRIBUTE_ENTRY.matcher(line).matches()),
			new Rule(BlockKind.TOC_MACRO, line -> TOC_MACRO.matcher(line.strip()).matches(),
					line -> TOC_MACRO.matcher(line.strip()).matches()),
			new Rule(BlockKind.ANCHOR, line -> ANCHOR.matcher(line).matches(),
					line -> ANCHOR.matcher(line).matches()),
			new Rule(BlockKind.ID_LINE, line -> ID_LINE.matcher(line).matches(),
					line -> ID_LINE.matcher(line).matches()),
			new Rule(BlockKind.ATTR_BLOCK, line -> ATTR_BLOCK.matcher(line).matches(),
					line -> ATTR_BLOCK.matcher(line.strip()).matches()),
			new Rule(BlockKind.BLOCK_TITLE, SharedParser::isBlockTitle, line -> false),
			// A heading does NOT interrupt a running paragraph (asciidoctor-lang TCK
			// block/paragraph/non-interrupting-lines; verified against @asciidoctor/core).
			new Rule(BlockKind.HEADING, line -> HEADING.matcher(line).matches(),
					line -> false),
			new Rule(BlockKind.DELIMITED, SharedParser::isDelimited, SharedParser::isDelimited),
			new Rule(BlockKind.ADMONITION_PARA, line -> ADMONITION_PARA.matcher(line).matches(),
					line -> ADMONITION_PARA.matcher(line).matches()),
			new Rule(BlockKind.IMAGE, line -> BLOCK_IMAGE.matcher(line).matches(),
					line -> BLOCK_IMAGE.matcher(line).matches()),
			new Rule(BlockKind.INCLUDE, line -> INCLUDE.matcher(line).matches(),
					line -> INCLUDE.matcher(line).matches()),
			new Rule(BlockKind.LIST, line -> {
				String s = line.strip();
				return LIST_ITEM.matcher(s).matches() || DLIST_ITEM.matcher(s).matches();
			}, line -> false));

	private final RenderOptions options;
	private final boolean resolveIncludes;

	private SharedParser(RenderOptions options, boolean resolveIncludes) {
		this.options = options;
		this.resolveIncludes = resolveIncludes;
	}

	public static BlockTree parse(String text, RenderOptions options) {
		return new SharedParser(options, true).parseBody(splitLines(text), false, 0, new HashSet<>(), 0);
	}

	/**
	 * Parses without resolving includes - no open-document or file-system access at all.
	 * Include blocks carry {@link Block.IncludeError#NOT_FOUND} with a null tree; consumers
	 * must not descend into them. The document model uses this on every keystroke.
	 */
	public static BlockTree parseUnresolved(String text) {
		return new SharedParser(null, false).parseBody(splitLines(text), false, 0, new HashSet<>(), 0);
	}

	private BlockTree parseBody(List<String> lines, boolean nested, int includeDepth, Set<Path> includedPaths,
			int lineBase) {
		List<Block> blocks = new ArrayList<>();
		String pendingId = null;
		String pendingTitle = null;
		Map<String, String> pendingAttrs = new LinkedHashMap<>();

		int i = 0;
		while (i < lines.size()) {
			String line = lines.get(i);
			switch (matchRule(line)) {
			case BLANK, PAGE_BREAK, COMMENT -> i++;
			case THEMATIC_BREAK -> {
				blocks.add(new Block.ThematicBreak(lineBase + i, lineBase + i));
				i++;
			}
			case COMMENT_BLOCK -> {
				int start = lineBase + i;
				i++;
				while (i < lines.size() && !lines.get(i).strip().startsWith("////")) {
					i++;
				}
				if (i < lines.size())
					i++;
				blocks.add(new Block.Comment(start, lineBase + i - 1));
			}
			case ATTRIBUTE_ENTRY -> {
				Matcher attr = groups(ATTRIBUTE_ENTRY, line);
				boolean unset = !(attr.group(1).isEmpty() && attr.group(3).isEmpty());
				blocks.add(new Block.AttributeEntry(attr.group(2), attr.group(4).strip(), unset, lineBase + i,
						lineBase + i));
				i++;
			}
			case TOC_MACRO -> {
				blocks.add(new Block.TocMacro(lineBase + i, lineBase + i));
				i++;
			}
			case ANCHOR -> {
				String id = groups(ANCHOR, line).group(1);
				pendingId = id;
				blocks.add(new Block.Anchor(id, lineBase + i, lineBase + i));
				i++;
			}
			case ID_LINE -> {
				String id = groups(ID_LINE, line).group(1);
				pendingId = id;
				blocks.add(new Block.Anchor(id, lineBase + i, lineBase + i));
				i++;
			}
			case ATTR_BLOCK -> {
				String battr = groups(ATTR_BLOCK, line).group(1);
				pendingAttrs.merge("raw", battr, (a, b) -> a + "," + b);
				if (battr.startsWith("source")) {
					pendingAttrs.put("style", "source");
					String[] parts = battr.split(",", 2);
					if (parts.length > 1) {
						pendingAttrs.put("lang", parts[1].strip());
					}
				} else if (battr.startsWith("options=")) {
					pendingAttrs.put("options", battr.substring("options=".length()).replace("\"", ""));
				} else {
					pendingAttrs.put("style", battr);
				}
				i++;
			}
			case BLOCK_TITLE -> {
				pendingTitle = line.strip().substring(1);
				i++;
			}
			case HEADING -> {
				Matcher heading = groups(HEADING, line);
				int level = heading.group(1).length();
				String title = heading.group(2).strip();
				String id = pendingId != null ? pendingId : slug(title);
				boolean section = !nested && !"discrete".equals(pendingAttrs.get("style"));
				blocks.add(new Block.Heading(level, title, id, section, lineBase + i, lineBase + i));
				pendingId = null;
				pendingTitle = null;
				pendingAttrs.clear();
				i++;
			}
			case DELIMITED -> {
				String delim = line.strip();
				int start = lineBase + i;
				int contentBase = start + 1;
				i++;
				List<String> blockLines = new ArrayList<>();
				while (i < lines.size() && !lines.get(i).strip().equals(delim)) {
					blockLines.add(lines.get(i));
					i++;
				}
				if (i < lines.size())
					i++;
				int end = lineBase + i - 1;

				String diagram = diagramType(pendingAttrs.get("style"));
				if (delim.equals("|===")) {
					blocks.add(new Block.Table(pendingTitle, pendingAttrs.getOrDefault("raw", ""), blockLines, start,
							end));
				} else if (delim.matches("-{4,}")) {
					blocks.add(new Block.Listing(pendingTitle, pendingId, diagram,
							diagram == null ? pendingAttrs.get("lang") : null, blockLines, start, end));
				} else if (delim.matches("\\.{4,}")) {
					blocks.add(new Block.Literal(pendingTitle, pendingId, diagram, blockLines, start, end));
				} else if (delim.matches("={4,}")) {
					blocks.add(new Block.Example(pendingTitle, pendingAttrs.getOrDefault("style", ""),
							parseBody(blockLines, true, includeDepth, includedPaths, contentBase), start, end));
				} else if (delim.matches("\\*{4,}")) {
					blocks.add(new Block.Sidebar(pendingTitle,
							parseBody(blockLines, true, includeDepth, includedPaths, contentBase), start, end));
				} else if (delim.matches("_{4,}")) {
					blocks.add(new Block.Quote(pendingTitle,
							parseBody(blockLines, true, includeDepth, includedPaths, contentBase), start, end));
				}
				pendingId = null;
				pendingTitle = null;
				pendingAttrs.clear();
			}
			case ADMONITION_PARA -> {
				Matcher admPara = groups(ADMONITION_PARA, line);
				int start = lineBase + i;
				List<String> para = new ArrayList<>();
				para.add(admPara.group(2));
				i++;
				while (i < lines.size() && !lines.get(i).strip().isEmpty() && !breaksParagraph(lines.get(i))) {
					para.add(lines.get(i));
					i++;
				}
				blocks.add(new Block.AdmonitionParagraph(admPara.group(1), para, start, lineBase + i - 1));
				pendingId = null;
				pendingTitle = null;
				pendingAttrs.clear();
			}
			case IMAGE -> {
				Matcher imgPara = groups(BLOCK_IMAGE, line);
				String[] parts = imgPara.group(2).split(",");
				String alt = parts.length > 0 ? parts[0].strip() : "";
				String width = parts.length > 1 ? parts[1].strip() : "";
				blocks.add(
						new Block.Image(imgPara.group(1), alt, width, pendingTitle, lineBase + i, lineBase + i));
				pendingId = null;
				pendingTitle = null;
				pendingAttrs.clear();
				i++;
			}
			case INCLUDE -> {
				blocks.add(
						resolveInclude(groups(INCLUDE, line).group(1), nested, includeDepth, includedPaths, lineBase + i));
				i++;
			}
			case LIST -> {
				ParsedList parsed = parseLists(lines, i, lineBase);
				if (parsed.block() != null) {
					blocks.add(parsed.block());
				}
				i = parsed.next();
				pendingId = null;
				pendingTitle = null;
				pendingAttrs.clear();
			}
			default -> {
				// PARAGRAPH: gather consecutive non-empty, non-breaking lines
				int start = lineBase + i;
				List<String> para = new ArrayList<>();
				while (i < lines.size() && !lines.get(i).strip().isEmpty() && !breaksParagraph(lines.get(i))) {
					para.add(lines.get(i));
					i++;
				}
				if (para.isEmpty()) {
					// Fail-safe (R-LC-8): a line that breaks a paragraph but starts no block of
					// its own (e.g. an indented "[attr]" line - ATTR_BLOCK starts match RAW,
					// breaksParagraph STRIPPED) must still make progress: render it as plain text.
					para.add(lines.get(i));
					i++;
				}
				blocks.add(new Block.Paragraph(pendingTitle, para, start, lineBase + i - 1));
				pendingId = null;
				pendingTitle = null;
				pendingAttrs.clear();
			}
			}
		}
		return new BlockTree(blocks);
	}

	private Block resolveInclude(String target, boolean nested, int includeDepth, Set<Path> includedPaths,
			int startLine) {
		if (!resolveIncludes) {
			// Model mode: no filesystem access; the consumer must not descend into includes.
			return new Block.Include(null, Block.IncludeError.NOT_FOUND, target, startLine, startLine);
		}
		if (includeDepth >= 10) {
			return new Block.Include(null, Block.IncludeError.CYCLE_OR_DEPTH_LIMIT, target, startLine, startLine);
		}
		Path p = options.baseDir() != null ? options.baseDir().resolve(target).normalize() : Path.of(target);
		if (includedPaths.contains(p)) {
			return new Block.Include(null, Block.IncludeError.CYCLE_OR_DEPTH_LIMIT, target, startLine, startLine);
		}
		Optional<String> txt = options.openDocuments().apply(p);
		String content = null;
		if (txt.isPresent()) {
			content = txt.get();
		} else if (Files.isRegularFile(p)) {
			try {
				content = Files.readString(p);
			} catch (IOException e) {
				// ignore
			}
		}
		if (content == null) {
			return new Block.Include(null, Block.IncludeError.NOT_FOUND, target, startLine, startLine);
		}
		Set<Path> newInc = new HashSet<>(includedPaths);
		newInc.add(p);
		// The included tree's line numbers refer to the included document, never to this one.
		return new Block.Include(parseBody(splitLines(content), nested, includeDepth + 1, newInc, 0), null, target,
				startLine, startLine);
	}

	private record ParsedList(Block block, int next) {
	}

	/**
	 * Port of the old parseLists: a description list is recognized first, otherwise a marker
	 * list whose items may carry nested lists and wrapped text as tails, in source order.
	 * Recursion stays in the same lines list, so the lineBase carries over unchanged.
	 */
	private ParsedList parseLists(List<String> lines, int i, int lineBase) {
		String first = lines.get(i).strip();
		Matcher dm = DLIST_ITEM.matcher(first);
		if (dm.matches()) {
			int start = lineBase + i;
			List<Block.DlEntry> entries = new ArrayList<>();
			while (i < lines.size()) {
				String l = lines.get(i).strip();
				if (l.isEmpty() || breaksParagraph(l))
					break;
				Matcher dlm = DLIST_ITEM.matcher(l);
				if (!dlm.matches())
					break;
				entries.add(new Block.DlEntry(dlm.group(1).strip(), dlm.group(2).strip()));
				i++;
			}
			return new ParsedList(new Block.Dlist(entries, start, lineBase + i - 1), i);
		}
		Matcher m = LIST_ITEM.matcher(first);
		if (m.matches()) {
			int start = lineBase + i;
			String marker = m.group(1);
			boolean isOl = marker.startsWith(".");
			String tag = isOl ? "ol" : "ul";
			List<Block.Item> items = new ArrayList<>();
			Block.Item current = null;
			while (i < lines.size()) {
				int startI = i;
				String l = lines.get(i).strip();
				if (l.equals("+") && current != null) {
					// R-LC-6/UC-LC-8: a lone "+" after the item continues it - the following
					// paragraph lines attach to the open item instead of ending the list.
					i++;
					List<String> cont = new ArrayList<>();
					while (i < lines.size()) {
						String cl = lines.get(i).strip();
						if (cl.isEmpty() || cl.equals("+") || breaksParagraph(cl)
								|| BLOCK_TITLE.matcher(cl).matches() || isListItemLine(cl)) {
							break;
						}
						cont.add(cl);
						i++;
					}
					if (!cont.isEmpty()) {
						current.tails().add(new Block.TailContinuation(cont));
					}
					continue;
				}
				if (l.isEmpty() || breaksParagraph(l) || BLOCK_TITLE.matcher(l).matches())
					break;
				Matcher lm = LIST_ITEM.matcher(l);
				if (lm.matches() && lm.group(1).equals(marker)) {
					String content = lm.group(2).strip();
					Block.Checkbox checkbox = Block.Checkbox.NONE;
					if (!isOl && content.startsWith("[x] ")) {
						checkbox = Block.Checkbox.CHECKED;
						content = content.substring(4);
					} else if (!isOl && content.startsWith("[ ] ")) {
						checkbox = Block.Checkbox.UNCHECKED;
						content = content.substring(4);
					}
					current = new Block.Item(content, checkbox, new ArrayList<>());
					items.add(current);
					i++;
				} else if (lm.matches() && lm.group(1).startsWith(marker.substring(0, 1))
						&& lm.group(1).length() > marker.length()) {
					ParsedList nestedList = parseLists(lines, i, lineBase);
					if (current != null) {
						current.tails().add(new Block.TailNested(nestedList.block()));
					}
					i = nestedList.next();
				} else if (lm.matches()) {
					break; // different kind of list, pop back up
				} else if (current != null) {
					// wrapped item text: a plain line continues the open item
					current.tails().add(new Block.TailWrapped(l));
					i++;
				} else {
					break; // fail-safe
				}
				if (i == startI)
					break; // fail-safe to prevent infinite loop
			}
			return new ParsedList(new Block.ListBlock(tag, items, start, lineBase + i - 1), i);
		}
		return new ParsedList(null, i + 1); // fallback
	}

	private static BlockKind matchRule(String line) {
		for (Rule rule : RULES) {
			if (rule.starts().test(line)) {
				return rule.kind();
			}
		}
		return BlockKind.PARAGRAPH;
	}

	/** The rule table already matched this line; run the pattern again to position its groups. */
	private static Matcher groups(Pattern pattern, String line) {
		Matcher m = pattern.matcher(line);
		m.matches();
		return m;
	}

	private static boolean breaksParagraph(String line) {
		for (Rule rule : RULES) {
			if (rule.breaksParagraph().test(line)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isListItemLine(String strippedLine) {
		return LIST_ITEM.matcher(strippedLine).matches() || DLIST_ITEM.matcher(strippedLine).matches();
	}

	private static boolean isBlockTitle(String line) {
		String s = line.strip();
		return s.startsWith(".") && s.length() > 1 && !s.startsWith("..") && !Character.isWhitespace(s.charAt(1))
				&& !s.matches("\\.{4,}");
	}

	private static boolean isDelimited(String line) {
		String s = line.strip();
		return s.matches("-{4,}") || s.matches("\\.{4,}") || s.matches("={4,}") || s.matches("\\*{4,}")
				|| s.matches("_{4,}") || s.equals("|===");
	}

	static List<String> splitLines(String text) {
		List<String> lines = new ArrayList<>();
		int start = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\n') {
				String line = text.substring(start, i);
				if (line.endsWith("\r")) {
					line = line.substring(0, line.length() - 1);
				}
				lines.add(line);
				start = i + 1;
			}
		}
		if (start <= text.length()) {
			String line = text.substring(start);
			if (line.endsWith("\r")) {
				line = line.substring(0, line.length() - 1);
			}
			if (!line.isEmpty() || !lines.isEmpty()) {
				lines.add(line);
			}
		}
		return lines;
	}

	private static String slug(String title) {
		String lower = title.toLowerCase();
		String replaced = lower.replaceAll("[^a-z0-9]+", "_");
		replaced = replaced.replaceAll("^_+", "").replaceAll("_+$", "");
		return "_" + replaced;
	}

	/** The diagram type of a block style such as {@code plantuml, name, svg}, or null for other blocks. */
	private static String diagramType(String style) {
		if (style == null)
			return null;
		String type = style.split(",", 2)[0].strip().toLowerCase();
		return type.equals("plantuml") || type.equals("mermaid") ? type : null;
	}
}