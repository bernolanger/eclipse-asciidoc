package com.vogella.asciidoc.lsp.server.render;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.vogella.asciidoc.lsp.server.parser.Block;
import com.vogella.asciidoc.lsp.server.parser.BlockTree;
import com.vogella.asciidoc.lsp.server.parser.InlineTokenizer;
import com.vogella.asciidoc.lsp.server.parser.SharedParser;

/**
 * Small AsciiDoc to HTML renderer in plain Java, used by the preview.
 * Unknown constructs render as plain paragraphs and never throw.
 */
public class AsciidocHtmlRenderer {

	private static final Pattern COLS_ATTR = Pattern.compile("cols\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^,\\]]*))");
	private static final Pattern COL_MULTIPLIER = Pattern.compile("^\\s*(\\d+)\\*");

	/** Marks where the table of contents may go, resolved once the whole document is rendered. */
	private static final String TOC_AT_HEADER = "<!--toc:header-->";
	private static final String TOC_AT_PREAMBLE = "<!--toc:preamble-->";
	private static final String TOC_AT_MACRO = "<!--toc:macro-->";

	private record Section(int level, String id, String title) {
	}

	/** Tried in order when an image is not found through {@code imagesdir}. */
	private static final List<String> IMAGE_FALLBACK_DIRS = List.of("images", "img");

	private final Map<String, String> attributes = new LinkedHashMap<>();
	private final List<Section> sections = new ArrayList<>();
	private RenderOptions options;
	private boolean preambleMarked;

	public String render(String text, RenderOptions options) {
		this.options = options;
		this.attributes.clear();
		this.sections.clear();
		this.preambleMarked = false;
		BlockTree tree = SharedParser.parse(text == null ? "" : text, options);
		StringBuilder body = new StringBuilder();
		renderBlocks(tree, true, body);
		return page(insertToc(body.toString()));
	}

	/** Puts the table of contents where the {@code toc} attribute asks for it and drops the other markers. */
	private String insertToc(String body) {
		String placement = attributes.get("toc");
		String marker = switch (placement == null ? "" : placement) {
		case "macro" -> TOC_AT_MACRO;
		case "preamble" -> TOC_AT_PREAMBLE;
		default -> TOC_AT_HEADER;
		};
		if (placement != null && !sections.isEmpty()) {
			String toc = tocHtml();
			if (body.contains(marker)) {
				body = body.replaceFirst(Pattern.quote(marker), Matcher.quoteReplacement(toc));
			} else if (!marker.equals(TOC_AT_MACRO)) {
				// without a document title Asciidoctor puts it at the top
				body = toc + body;
			}
		}
		return body.replace(TOC_AT_HEADER, "").replace(TOC_AT_PREAMBLE, "").replace(TOC_AT_MACRO, "");
	}

	private String tocHtml() {
		int maxLevel = 2;
		try {
			maxLevel = Integer.parseInt(attributes.getOrDefault("toclevels", "2").strip());
		} catch (NumberFormatException e) {
			// keep the default
		}
		String title = attributes.getOrDefault("toc-title", "Table of Contents");
		StringBuilder toc = new StringBuilder("<nav id=\"toc\" class=\"toc\">\n<div id=\"toctitle\">")
				.append(inline(title)).append("</div>\n");
		int depth = 0;
		for (Section section : sections) {
			// "==" is section level 1, one below the document title
			int level = section.level() - 1;
			if (level < 1 || level > maxLevel) {
				continue;
			}
			if (level > depth) {
				while (depth < level) {
					toc.append(depth == 0 ? "" : "\n").append("<ul>\n<li>");
					depth++;
				}
			} else {
				toc.append("</li>\n");
				while (depth > level) {
					toc.append("</ul>\n</li>\n");
					depth--;
				}
				toc.append("<li>");
			}
			toc.append("<a href=\"#").append(escape(section.id())).append("\">").append(section.title()).append("</a>");
		}
		while (depth > 0) {
			toc.append("</li>\n</ul>\n");
			depth--;
		}
		return toc.append("</nav>\n").toString();
	}

	private void renderBlocks(BlockTree tree, boolean topLevel, StringBuilder out) {
		for (Block block : tree.blocks()) {
			renderBlock(block, topLevel, out);
		}
	}

	private void renderBlock(Block block, boolean topLevel, StringBuilder out) {
		switch (block) {
		case Block.ThematicBreak ignored -> out.append("<hr>\n");
		case Block.Anchor ignored -> {
		}
		case Block.Comment ignored -> {
		}
		case Block.AttributeEntry entry -> {
			if (entry.unset()) {
				attributes.remove(entry.name());
			} else {
				attributes.put(entry.name(), entry.value());
			}
		}
		case Block.TocMacro ignored -> out.append(TOC_AT_MACRO).append("\n");
		case Block.Heading heading -> renderHeading(heading, topLevel, out);
		case Block.Listing listing -> renderListing(listing, out);
		case Block.Literal literal -> renderLiteral(literal, out);
		case Block.Example example -> {
			String style = example.style();
			if (List.of("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION").contains(style)) {
				out.append("<div class=\"admonition ").append(style.toLowerCase()).append("\">");
				out.append("<strong>").append(style.charAt(0)).append(style.substring(1).toLowerCase())
						.append("</strong>");
			} else {
				out.append("<div class=\"example\">");
			}
			appendTitle(example.title(), out);
			renderBlocks(example.content(), false, out);
			out.append("</div>\n");
		}
		case Block.Sidebar sidebar -> {
			out.append("<aside class=\"sidebar\">\n");
			appendTitle(sidebar.title(), out);
			renderBlocks(sidebar.content(), false, out);
			out.append("</aside>\n");
		}
		case Block.Quote quote -> {
			out.append("<blockquote>\n");
			appendTitle(quote.title(), out);
			renderBlocks(quote.content(), false, out);
			out.append("</blockquote>\n");
		}
		case Block.Table table -> {
			appendTitle(table.title(), out);
			renderTable(table.lines(), table.rawAttrs(), out);
		}
		case Block.AdmonitionParagraph admonition -> {
			String type = admonition.type();
			out.append("<div class=\"admonition ").append(type.toLowerCase()).append("\">");
			out.append("<strong>").append(type.charAt(0)).append(type.substring(1).toLowerCase()).append("</strong>");
			out.append("<p>");
			List<String> para = admonition.lines();
			for (int k = 0; k < para.size(); k++) {
				String l = para.get(k);
				boolean hardBreak = l.endsWith(" +");
				String tp = hardBreak ? l.substring(0, l.length() - 2) : l;
				out.append(inline(tp.strip()));
				if (hardBreak)
					out.append("<br>");
				if (k < para.size() - 1)
					out.append("\n");
			}
			out.append("</p></div>\n");
		}
		case Block.Image image -> {
			String imgSrc = resolveImage(image.target());
			if (imgSrc == null) {
				out.append("<span class=\"missing\">image not found: ").append(escape(image.target()))
						.append("</span>\n");
			} else {
				out.append("<figure>");
				out.append("<img src=\"").append(imgSrc).append("\" alt=\"").append(escape(image.alt())).append("\"");
				if (!image.width().isEmpty())
					out.append(" width=\"").append(escape(image.width())).append("\"");
				out.append(">");
				if (image.title() != null) {
					out.append("<figcaption>").append(inline(image.title())).append("</figcaption>");
				}
				out.append("</figure>\n");
			}
		}
		case Block.Include include -> {
			if (include.error() == null) {
				renderBlocks(include.included(), topLevel, out);
			} else if (include.error() == Block.IncludeError.CYCLE_OR_DEPTH_LIMIT) {
				out.append("<p class=\"error\">include cycle or depth limit reached: ").append(escape(include.target()))
						.append("</p>\n");
			} else {
				out.append("<p class=\"error\">include not found: ").append(escape(include.target())).append("</p>\n");
			}
		}
		case Block.ListBlock list -> renderList(list, out);
		case Block.Dlist dlist -> {
			out.append("<dl>\n");
			for (Block.DlEntry entry : dlist.entries()) {
				out.append("<dt>").append(inline(entry.term())).append("</dt>\n");
				out.append("<dd>").append(inline(entry.definition())).append("</dd>\n");
			}
			out.append("</dl>\n");
		}
		case Block.Paragraph paragraph -> appendParagraph(out, paragraph.lines(), paragraph.title());
		}
	}

	private void renderHeading(Block.Heading heading, boolean topLevel, StringBuilder out) {
		if (heading.section() && heading.level() == 2 && !preambleMarked) {
			out.append(TOC_AT_PREAMBLE).append("\n");
			preambleMarked = true;
		}
		out.append("<h").append(heading.level()).append(" id=\"").append(escape(heading.id())).append("\">")
				.append(inline(heading.title())).append("</h").append(heading.level()).append(">\n");
		if (heading.level() == 1 && topLevel) {
			out.append(TOC_AT_HEADER).append("\n");
		} else if (heading.section()) {
			sections.add(new Section(heading.level(), heading.id(), inline(heading.title())));
		}
	}

	private void renderListing(Block.Listing listing, StringBuilder out) {
		if (listing.diagram() != null) {
			renderDiagram(listing.diagram(), listing.id(), listing.title(),
					String.join("\n", listing.lines()), out);
			return;
		}
		appendTitle(listing.title(), out);
		out.append("<pre>");
		if (listing.lang() != null) {
			out.append("<code class=\"language-").append(escape(listing.lang())).append("\">");
		} else {
			out.append("<code>");
		}
		for (String bl : listing.lines()) {
			out.append(escape(bl)).append("\n");
		}
		out.append("</code></pre>\n");
	}

	private void renderLiteral(Block.Literal literal, StringBuilder out) {
		if (literal.diagram() != null) {
			renderDiagram(literal.diagram(), literal.id(), literal.title(),
					String.join("\n", literal.lines()), out);
			return;
		}
		appendTitle(literal.title(), out);
		out.append("<pre>");
		for (String bl : literal.lines()) {
			out.append(escape(bl)).append("\n");
		}
		out.append("</pre>\n");
	}

	private void renderDiagram(String diagram, String id, String title, String source, StringBuilder out) {
		out.append("<figure class=\"diagram\"");
		if (id != null)
			out.append(" id=\"").append(escape(id)).append("\"");
		out.append(">\n");
		if (diagram.equals("plantuml")) {
			out.append(PlantUmlRenderer.toSvg(source)).append("\n");
		} else {
			// rendered in the browser by the preview, which loads mermaid.js for these blocks
			out.append("<pre class=\"mermaid\">").append(escape(source)).append("</pre>\n");
		}
		if (title != null)
			out.append("<figcaption>").append(inline(title)).append("</figcaption>\n");
		out.append("</figure>\n");
	}

	private void renderList(Block.ListBlock list, StringBuilder out) {
		out.append("<").append(list.tag()).append(">\n");
		for (Block.Item item : list.items()) {
			out.append("<li>");
			if (item.checkbox() == Block.Checkbox.CHECKED) {
				out.append("<input type=\"checkbox\" disabled checked> ");
			} else if (item.checkbox() == Block.Checkbox.UNCHECKED) {
				out.append("<input type=\"checkbox\" disabled> ");
			}
			out.append(inline(item.text()));
			for (Block.Tail tail : item.tails()) {
				if (tail instanceof Block.TailNested nested) {
					renderBlock(nested.list(), false, out);
				} else {
					out.append(" ").append(inline(((Block.TailWrapped) tail).text()));
				}
			}
			out.append("</li>\n");
		}
		out.append("</").append(list.tag()).append(">\n");
	}

	private void appendTitle(String title, StringBuilder out) {
		if (title != null) {
			out.append("<div class=\"title\">").append(inline(title)).append("</div>\n");
		}
	}

	/**
	 * Renders the content of a {@code |===} block, flowing the cells into rows by
	 * the column count, so a row may span several source lines.
	 */
	private void renderTable(List<String> blockLines, String rawAttrs, StringBuilder out) {
		List<String> cells = new ArrayList<>();
		int firstLineCells = -1;
		boolean firstLineThenBlank = false;
		for (int k = 0; k < blockLines.size(); k++) {
			String bl = blockLines.get(k).strip();
			if (bl.isEmpty()) {
				continue;
			}
			String[] parts = bl.split("\\|", -1);
			// text before the first separator continues the previous cell
			if (!parts[0].isBlank() && !cells.isEmpty()) {
				int last = cells.size() - 1;
				cells.set(last, cells.get(last) + " " + parts[0].strip());
			}
			for (int j = 1; j < parts.length; j++) {
				cells.add(parts[j].strip());
			}
			if (firstLineCells < 0) {
				firstLineCells = parts.length - 1;
				firstLineThenBlank = k == 0 && k + 1 < blockLines.size() && blockLines.get(k + 1).isBlank();
			}
		}
		int columns = columnCount(rawAttrs);
		if (columns <= 0) {
			columns = Math.max(1, firstLineCells);
		}
		boolean header;
		if (rawAttrs.contains("noheader")) {
			header = false;
		} else {
			header = rawAttrs.contains("header") || firstLineThenBlank;
		}

		out.append("<table>\n");
		for (int start = 0; start < cells.size(); start += columns) {
			String tag = start == 0 && header ? "th" : "td";
			out.append("<tr>");
			for (int j = start; j < Math.min(start + columns, cells.size()); j++) {
				out.append("<").append(tag).append(">").append(inline(cells.get(j))).append("</").append(tag)
						.append(">");
			}
			out.append("</tr>\n");
		}
		out.append("</table>\n");
	}

	/** Returns the column count given by a {@code cols} attribute, or 0 when there is none. */
	private static int columnCount(String rawAttrs) {
		Matcher m = COLS_ATTR.matcher(rawAttrs);
		if (!m.find()) {
			return 0;
		}
		String spec = Optional.ofNullable(m.group(1)).or(() -> Optional.ofNullable(m.group(2))).orElse(m.group(3))
				.strip();
		if (spec.matches("\\d+")) {
			return Integer.parseInt(spec);
		}
		int count = 0;
		for (String col : spec.split("[,;]")) {
			Matcher multiplier = COL_MULTIPLIER.matcher(col);
			count += multiplier.find() ? Integer.parseInt(multiplier.group(1)) : 1;
		}
		return count;
	}

	private void appendParagraph(StringBuilder out, List<String> para, String title) {
		if (para.isEmpty())
			return;
		if (title != null) {
			out.append("<div class=\"title\">").append(inline(title)).append("</div>\n");
		}
		StringBuilder content = new StringBuilder();
		for (int k = 0; k < para.size(); k++) {
			String line = para.get(k);
			boolean hardBreak = line.endsWith(" +");
			String textPart = hardBreak ? line.substring(0, line.length() - 2) : line;
			content.append(inline(textPart.strip()));
			if (hardBreak)
				content.append("<br>");
			if (k < para.size() - 1)
				content.append("\n");
		}
		out.append("<p>").append(content).append("</p>\n");
	}

	String inline(String raw) {
		if (raw == null)
			return "";
		InlineTokenizer.Tokenized tk = InlineTokenizer.tokenize(raw);
		return tk.restore(applyInline(substituteAttributes(tk.text())));
	}

	private String applyInline(String s) {
		// First extract +literal+ and escape everything else
		List<String> literals = new ArrayList<>();
		Matcher lm = Pattern.compile("\\+(.*?)\\+").matcher(s);
		StringBuilder sb1 = new StringBuilder();
		while (lm.find()) {
			literals.add(escape(lm.group(1)));
			lm.appendReplacement(sb1, "\u0000");
		}
		lm.appendTail(sb1);

		s = escape(sb1.toString());

		s = s.replaceAll("\\*\\*(.+?)\\*\\*", "<strong>$1</strong>");
		s = s.replaceAll("(?<![\\w*])\\*(\\S(?:.*?\\S)?)\\*(?![\\w*])", "<strong>$1</strong>");
		s = s.replaceAll("__(.+?)__", "<em>$1</em>");
		s = s.replaceAll("(?<![\\w_])_(\\S(?:.*?\\S)?)_(?![\\w_])", "<em>$1</em>");
		s = s.replaceAll("`(.+?)`", "<code>$1</code>");

		s = s.replaceAll("#(.+?)#", "<mark>$1</mark>");
		s = s.replaceAll("\\^(.+?)\\^", "<sup>$1</sup>");
		s = s.replaceAll("~(.+?)~", "<sub>$1</sub>");

		s = s.replaceAll("kbd:\\[(.+?)\\]", "<kbd>$1</kbd>");
		s = s.replaceAll("btn:\\[(.+?)\\]", "<b class=\"button\">$1</b>");
		s = s.replaceAll("menu:(.+?)\\[(.+?)\\]", "<span class=\"menu\">$1&gt;$2</span>");

		// Links
		s = s.replaceAll("https?://(?:[\\w\\./\\-?=#]|&amp;)+(?:\\[(.*?)\\])?", "\u0001$0\u0002");
		s = s.replaceAll("link:([^\\[]+)\\[(.*?)\\]", "\u0003$1\u0004$2\u0005");
		s = s.replaceAll("xref:([^\\[]+)\\[(.*?)\\]", "\u0006$1\u0004$2\u0005");
		s = s.replaceAll("&lt;&lt;([^,&]+)(?:,(.*?))?&gt;&gt;", "\u0006$1\u0004$2\u0005");

		// Image inline
		s = s.replaceAll("image:([^\\[]+)\\[(.*?)\\]", "\u0007$1\u0004$2\u0005");

		// Restore links
		Matcher urlM = Pattern.compile("\\u0001(https?://(?:[\\w\\./\\-?=#]|&amp;)+)(?:\\[(.*?)\\])?\\u0002").matcher(s);
		StringBuilder b = new StringBuilder();
		while (urlM.find()) {
			String url = urlM.group(1);
			String txt = urlM.group(2) != null && !urlM.group(2).isEmpty() ? urlM.group(2) : url;
			urlM.appendReplacement(b, Matcher.quoteReplacement("<a href=\"" + url + "\">" + txt + "</a>"));
		}
		urlM.appendTail(b);
		s = b.toString();

		Matcher linkM = Pattern.compile("\\u0003(.*?)\\u0004(.*?)\\u0005").matcher(s);
		b = new StringBuilder();
		while (linkM.find()) {
			String target = linkM.group(1);
			String txt = linkM.group(2);
			if (txt.isEmpty())
				txt = target;
			String href = target;
			if (!target.startsWith("http://") && !target.startsWith("https://")) {
				Path p = options.baseDir() != null ? options.baseDir().resolve(target).normalize() : Path.of(target);
				href = p.toUri().toString();
			}
			linkM.appendReplacement(b, Matcher.quoteReplacement("<a href=\"" + href + "\">" + txt + "</a>"));
		}
		linkM.appendTail(b);
		s = b.toString();

		Matcher xrefM = Pattern.compile("\\u0006(.*?)\\u0004(.*?)\\u0005").matcher(s);
		b = new StringBuilder();
		while (xrefM.find()) {
			String target = xrefM.group(1);
			String txt = xrefM.group(2);
			if (txt == null || txt.isEmpty() || txt.equals("null"))
				txt = target;
			String href;
			if (!target.contains(".adoc")) {
				href = "#" + target;
			} else {
				String[] parts = target.split("#", 2);
				Path p = options.baseDir() != null ? options.baseDir().resolve(parts[0]).normalize() : Path.of(parts[0]);
				href = p.toUri().toString() + (parts.length > 1 ? "#" + parts[1] : "");
			}
			xrefM.appendReplacement(b, Matcher.quoteReplacement("<a href=\"" + href + "\">" + txt + "</a>"));
		}
		xrefM.appendTail(b);
		s = b.toString();

		Matcher imgM = Pattern.compile("\\u0007(.*?)\\u0004(.*?)\\u0005").matcher(s);
		b = new StringBuilder();
		while (imgM.find()) {
			String target = imgM.group(1);
			String alt = imgM.group(2);
			String imgSrc = resolveImage(target);
			String imgTag;
			if (imgSrc == null) {
				imgTag = "<span class=\"missing\">image not found: " + escape(target) + "</span>";
			} else {
				imgTag = "<img src=\"" + imgSrc + "\" alt=\"" + escape(alt) + "\">";
			}
			imgM.appendReplacement(b, Matcher.quoteReplacement(imgTag));
		}
		imgM.appendTail(b);
		s = b.toString();

		// Restore literals
		for (String lit : literals) {
			s = s.replaceFirst("\u0000", Matcher.quoteReplacement(lit));
		}

		return s;
	}

	private String resolveImage(String target) {
		Path p = locateImage(target);
		if (p == null) {
			return null;
		}
		if (options.inlineImages()) {
			try {
				long size = Files.size(p);
				if (size <= 10 * 1024 * 1024) {
					String mime = null;
					String name = p.getFileName().toString().toLowerCase();
					if (name.endsWith(".png"))
						mime = "image/png";
					else if (name.endsWith(".jpg") || name.endsWith(".jpeg"))
						mime = "image/jpeg";
					else if (name.endsWith(".gif"))
						mime = "image/gif";
					else if (name.endsWith(".svg"))
						mime = "image/svg+xml";
					else if (name.endsWith(".webp"))
						mime = "image/webp";

					if (mime != null) {
						byte[] bytes = Files.readAllBytes(p);
						return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
					}
				}
			} catch (IOException e) {
			}
		}
		return p.toUri().toString();
	}

	/** Looks the target up through {@code imagesdir}, then in the conventional image folders. */
	private Path locateImage(String target) {
		String imagesdir = attributes.getOrDefault("imagesdir", "");
		List<String> dirs = new ArrayList<>();
		dirs.add(imagesdir);
		for (String fallback : IMAGE_FALLBACK_DIRS) {
			if (!fallback.equals(imagesdir)) {
				dirs.add(fallback);
			}
		}
		for (String dir : dirs) {
			Path p = Path.of(dir, target);
			if (options.baseDir() != null) {
				p = options.baseDir().resolve(p).normalize();
			}
			if (Files.isRegularFile(p)) {
				return p;
			}
		}
		return null;
	}

	private String substituteAttributes(String s) {
		Matcher m = Pattern.compile("\\{([A-Za-z0-9_][A-Za-z0-9_-]*)\\}").matcher(s);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			String name = m.group(1);
			String value = attributes.get(name);
			m.appendReplacement(sb, Matcher.quoteReplacement(value != null ? value : m.group(0)));
		}
		m.appendTail(sb);
		return sb.toString();
	}

	static String escape(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
			case '&' -> sb.append("&amp;");
			case '<' -> sb.append("&lt;");
			case '>' -> sb.append("&gt;");
			case '"' -> sb.append("&quot;");
			default -> sb.append(c);
			}
		}
		return sb.toString();
	}

	public static String errorPage(String message) {
		return new AsciidocHtmlRenderer().page("<p class=\"error\">" + escape(message) + "</p>\n");
	}

	private String page(String body) {
		return """
				<!DOCTYPE html>
				<html>
				<head>
				<meta charset="utf-8">
				<style>
				""" + STYLE + """
				</style>
				</head>
				<body>
				""" + body + """
				</body>
				</html>
				""";
	}

	private static final String STYLE = """
			body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
			  padding: 1em; line-height: 1.5; }
			pre { background: #f5f5f5; padding: 0.6em; border-radius: 4px; overflow: auto; }
			code { background: #f5f5f5; border-radius: 3px; padding: 0.1em 0.3em; }
			pre code { background: none; padding: 0; }
			a { color: #0b5cad; }
			a:visited { color: #6b3fa0; }
			table { border-collapse: collapse; }
			th, td { border: 1px solid #ccc; padding: 0.3em 0.6em; }
			figure { margin: 1em 0; }
			figure img { max-width: 100%; }
			figure.diagram svg { max-width: 100%; height: auto; }
			pre.mermaid { background: none; }
			.title { font-weight: bold; }
			.toc { border: 1px solid #ddd; padding: 0.4em 1em; margin: 1em 0; background: #fafafa; }
			#toctitle { font-weight: bold; }
			.toc ul { list-style: none; padding-left: 1.2em; margin: 0.2em 0; }
			.admonition { border-left: 4px solid #888; padding: 0.2em 0.8em; margin: 1em 0; background: #fafafa; }
			.admonition.note { border-left-color: #2196f3; }
			.admonition.tip { border-left-color: #4caf50; }
			.admonition.important { border-left-color: #e91e63; }
			.admonition.warning { border-left-color: #ff9800; }
			.admonition.caution { border-left-color: #ff5722; }
			.sidebar { background: #f0f0f0; border: 1px solid #ddd; padding: 0.6em 1em; margin: 1em 0; }
			blockquote { border-left: 4px solid #ccc; margin: 1em 0; padding: 0.2em 1em; color: #555; }
			.error, .missing { color: #b00020; }
			kbd { background: #eee; border: 1px solid #b4b4b4; border-radius: 3px; padding: 0.1em 0.4em; }
			@media (prefers-color-scheme: dark) {
			  body { background: #1e1e1e; color: #d4d4d4; }
			  a { color: #6cb6ff; }
			  a:visited { color: #d0a3e8; }
			  pre, code { background: #2a2a2a; }
			  th, td { border-color: #555; }
			  .admonition { background: #262626; }
			  .sidebar, .toc { background: #262626; border-color: #444; }
			  kbd { background: #333; border-color: #555; }
			}
			""";
}