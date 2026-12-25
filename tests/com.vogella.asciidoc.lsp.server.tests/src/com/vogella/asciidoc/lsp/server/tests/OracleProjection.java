package com.vogella.asciidoc.lsp.server.tests;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.vogella.asciidoc.lsp.server.parser.Block;
import com.vogella.asciidoc.lsp.server.parser.BlockTree;
import com.vogella.asciidoc.lsp.server.parser.InlineNode;
import com.vogella.asciidoc.lsp.server.parser.InlineTokenizer;
import com.vogella.asciidoc.lsp.server.parser.SharedParser;
import com.vogella.asciidoc.lsp.server.render.RenderOptions;

/**
 * Test-side projection of the production parser tree into the golden shape produced by
 * scripts/oracle/generate-goldens.cjs (@asciidoctor/core, dev-time oracle only - plan
 * decision D3). The walker/normalize rules mirror that script 1:1; the committed files in
 * oracle/golden/ are the living examples of the schema.
 *
 * <p>Where the parser structurally cannot reproduce an Asciidoctor result (list attachment
 * across blank lines, verse blocks, checkbox marker variants), the divergence is documented
 * as a known delta in {@link OracleGoldenTest} instead of being papered over here.
 */
final class OracleProjection {

	private OracleProjection() {
	}

	/** Parses {@code adoc} with the production parser and projects it into {@code {"blocks": [...]}}. */
	static JsonObject project(String adoc, Path baseDir) {
		BlockTree tree = SharedParser.parse(adoc, RenderOptions.simple(baseDir));
		JsonObject root = new JsonObject();
		root.add("blocks", projectBlocks(tree.blocks(), seededAttributes()));
		return root;
	}

	private static Map<String, String> seededAttributes() {
		Map<String, String> attrs = new LinkedHashMap<>();
		// Test-side approximation of the Asciidoctor built-ins {plus}/{vbar}/{caret};
		// the production renderer does not seed these ({plus} stays literal there).
		attrs.put("plus", "+");
		attrs.put("vbar", "|");
		attrs.put("caret", "^");
		return attrs;
	}

	// ---------- blocks ----------

	private static JsonArray projectBlocks(List<Block> blocks, Map<String, String> attrs) {
		JsonArray out = new JsonArray();
		int i = 0;
		while (i < blocks.size()) {
			Block b = blocks.get(i);
			if (b instanceof Block.Heading h && h.level() > 1 && h.section()) {
				// Section: group following blocks until the next heading of same or higher
				// level. Our heading level = Asciidoctor level + 1, so the golden's
				// section level equals our heading level directly.
				int end = i + 1;
				while (end < blocks.size()) {
					Block nb = blocks.get(end);
					if (nb instanceof Block.Heading nh && nh.level() <= h.level())
						break;
					end++;
				}
				out.add(sectionNode(h.level(), h.title(),
						projectBlocks(blocks.subList(i + 1, end), attrs)));
				i = end;
				continue;
			}
			if (b instanceof Block.Heading h && h.level() == 1) {
				i++; // document title: the script splits level-0 sections, title goes away
				continue;
			}
			out.addAll(projectBlock(b, attrs));
			i++;
		}
		return out;
	}

	private static JsonArray projectBlock(Block b, Map<String, String> attrs) {
		JsonArray out = new JsonArray();
		switch (b) {
		case Block.Heading h -> // discrete heading: golden shape is a title-only section
			out.add(sectionNode(h.level(), h.title(), new JsonArray()));
		case Block.Paragraph p -> out
				.add(paragraphNode(p.title(), inlineLines(p.lines(), attrs)));
		case Block.AdmonitionParagraph ap -> out
				.add(admonitionNode(ap.type(), inlineLines(ap.lines(), attrs)));
		case Block.Listing l -> out.add(listingNode("listing", l.title(), l.lines()));
		case Block.Literal li -> out.add(listingNode("literal", li.title(), li.lines()));
		case Block.Example ex -> exampleNode(ex, attrs).forEach(out::add);
		case Block.Sidebar s -> out.add(ctxBlocks("sidebar", s.title(),
				projectBlocks(s.content().blocks(), attrs)));
		case Block.Quote q -> quoteNode(q, attrs).forEach(out::add);
		case Block.Table t -> out.add(tableNode(t));
		case Block.Image im -> out.add(imageNode(im));
		case Block.Include inc -> {
			if (inc.error() == null && inc.included() != null)
				out.addAll(projectBlocks(inc.included().blocks(), attrs));
		}
		case Block.ListBlock lb -> out.add(listNode(lb, attrs));
		case Block.Dlist dl -> out.add(dlistNode(dl, attrs));
		case Block.ThematicBreak tb -> out.add(typeNode("thematicBreak"));
		case Block.AttributeEntry ae -> {
			if (ae.unset())
				attrs.remove(ae.name());
			else
				attrs.put(ae.name(), ae.value());
		}
		// Anchor/Comment/TocMacro are invisible in the golden schema
		// (script: comment/anchor/toc -> [])
		case Block.Anchor ignored -> {
		}
		case Block.Comment ignored -> {
		}
		case Block.TocMacro ignored -> {
		}
		}
		return out;
	}

	private static List<JsonObject> exampleNode(Block.Example ex, Map<String, String> attrs) {
		JsonArray blocks = projectBlocks(ex.content().blocks(), attrs);
		String style = ex.style() == null ? "" : ex.style().toUpperCase();
		switch (style) {
		case "NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION":
			return blocks.size() > 0 ? List.of(admonitionBlocks(style, blocks))
					: List.of(admonitionNode(style, new JsonArray()));
		default:
			return List.of(ctxBlocks("example", ex.title(), blocks));
		}
	}

	private static List<JsonObject> quoteNode(Block.Quote q, Map<String, String> attrs) {
		JsonArray blocks = projectBlocks(q.content().blocks(), attrs);
		if (blocks.size() > 0)
			return List.of(ctxBlocks("quote", q.title(), blocks));
		// script fallback: an empty quote degrades to a paragraph (no corpus hit expected)
		return List.of(paragraphNode(q.title(), new JsonArray()));
	}

	private static JsonObject listNode(Block.ListBlock lb, Map<String, String> attrs) {
		JsonObject o = typeNode("ol".equals(lb.tag()) ? "olist" : "ulist");
		JsonArray items = new JsonArray();
		for (Block.Item item : lb.items()) {
			JsonObject io = new JsonObject();
			List<String> lines = new ArrayList<>();
			lines.add(item.text());
			for (Block.Tail t : item.tails()) {
				if (t instanceof Block.TailWrapped w)
					lines.add(w.text());
			}
			io.add("inlines", inlineLines(lines, attrs));
			JsonArray blocks = new JsonArray();
			for (Block.Tail t : item.tails()) {
				if (t instanceof Block.TailNested n) {
					blocks.addAll(projectBlock(n.list(), attrs));
				} else if (t instanceof Block.TailContinuation c) {
					blocks.add(paragraphNode(null, inlineLines(c.lines(), attrs)));
				}
			}
			io.add("blocks", blocks);
			items.add(io);
		}
		o.add("items", items);
		return o;
	}

	private static JsonObject dlistNode(Block.Dlist dl, Map<String, String> attrs) {
		JsonObject o = typeNode("dlist");
		JsonArray items = new JsonArray();
		for (Block.DlEntry e : dl.entries()) {
			JsonObject io = new JsonObject();
			io.add("termInlines", inlineLines(List.of(e.term()), attrs));
			io.add("definitionInlines", e.definition() == null || e.definition().isEmpty()
					? new JsonArray()
					: inlineLines(List.of(e.definition()), attrs));
			items.add(io);
		}
		o.add("items", items);
		return o;
	}
	// ---------- node factories ----------

	private static JsonObject typeNode(String type) {
		JsonObject o = new JsonObject();
		o.add("type", new JsonPrimitive(type));
		return o;
	}

	private static JsonObject sectionNode(int level, String title, JsonArray blocks) {
		JsonObject o = typeNode("section");
		o.add("level", new JsonPrimitive(level));
		addTitle(o, title);
		o.add("blocks", blocks);
		return o;
	}

	private static JsonObject paragraphNode(String title, JsonArray inlines) {
		JsonObject o = typeNode("paragraph");
		addTitle(o, title);
		o.add("inlines", inlines);
		return o;
	}

	private static JsonObject admonitionNode(String style, JsonArray inlines) {
		JsonObject o = typeNode("admonition");
		o.add("style", new JsonPrimitive(style.toUpperCase()));
		o.add("inlines", inlines);
		return o;
	}

	private static JsonObject admonitionBlocks(String style, JsonArray blocks) {
		JsonObject o = typeNode("admonition");
		o.add("style", new JsonPrimitive(style.toUpperCase()));
		o.add("blocks", blocks);
		return o;
	}

	private static JsonObject ctxBlocks(String type, String title, JsonArray blocks) {
		JsonObject o = typeNode(type);
		addTitle(o, title);
		o.add("blocks", blocks);
		return o;
	}

	private static JsonObject listingNode(String type, String title, List<String> lines) {
		JsonObject o = typeNode(type);
		addTitle(o, title);
		o.add("value", new JsonPrimitive(String.join("\n", lines)));
		return o;
	}

	private static JsonObject tableNode(Block.Table t) {
		JsonObject o = typeNode("table");
		addTitle(o, t.title());
		return o;
	}

	private static JsonObject imageNode(Block.Image im) {
		JsonObject o = typeNode("image");
		addTitle(o, im.title());
		o.add("target", new JsonPrimitive(im.target()));
		return o;
	}

	private static void addTitle(JsonObject o, String title) {
		o.add("title", title == null ? JsonNull.INSTANCE : new JsonPrimitive(titleOf(title)));
	}

	/** The script's titleOf: collapse + trim of the raw title text (no markup tokenizing). */
	private static String titleOf(String raw) {
		return collapse(raw).trim();
	}

	// ---------- inline ----------

	private static JsonArray inlineLines(List<String> lines, Map<String, String> attrs) {
		List<String> stripped = new ArrayList<>(lines.size());
		for (String line : lines)
			stripped.add(stripTrailingLineBreak(line));
		return normalize(mapNodes(InlineTokenizer.tokenize(String.join("\n", stripped), attrs)));
	}

	/** AsciiDoc hard line break: one or more spaces followed by '+' at the end of a line. */
	private static String stripTrailingLineBreak(String line) {
		int end = line.length();
		if (end == 0 || line.charAt(end - 1) != '+')
			return line;
		int j = end - 1;
		while (j > 0 && line.charAt(j - 1) == ' ')
			j--;
		return j == end - 1 ? line : line.substring(0, j);
	}

	private static JsonArray mapNodes(List<InlineNode> nodes) {
		JsonArray out = new JsonArray();
		for (InlineNode n : nodes)
			mapNode(n, out);
		return out;
	}

	private static void mapNode(InlineNode n, JsonArray out) {
		switch (n) {
		case InlineNode.Raw r -> out.add(textNode(r.text()));
		case InlineNode.Literal l -> out.add(textNode(l.text()));
		case InlineNode.Markup m -> {
			JsonObject o = new JsonObject();
			o.add("kind", new JsonPrimitive(m.tag()));
			o.add("inlines", mapNodes(m.children()));
			out.add(o);
		}
		case InlineNode.Passthrough p -> out.add(passthroughNode(p));
		case InlineNode.Macro macro -> mapMacro(macro, out);
		}
	}

	private static JsonObject passthroughNode(InlineNode.Passthrough p) {
		// Empty subs: RAW passes the content through (tags removed for the text
		// comparison), CHARACTER_DATA stays verbatim. Non-empty subs: documented
		// approximation - the corpus has no such case; content is treated as text.
		if (!p.subs().isEmpty())
			return textNode(p.content());
		if (p.level() == InlineTokenizer.Level.RAW)
			return textNode(p.content().replaceAll("<[^>]*>", ""));
		return textNode(p.content());
	}

	private static void mapMacro(InlineNode.Macro m, JsonArray out) {
		String label = InlineTokenizer.plainText(m.label());
		switch (m.kind()) {
		case URL, LINK -> {
			if (!label.isEmpty())
				out.addAll(mapNodes(m.label()));
			else
				out.add(textNode(InlineTokenizer.plainText(m.target())));
		}
		case XREF, ANCHOR -> {
			// mirror of the Oracle's unresolved-cross-reference rendering ([target] text)
			if (!label.isEmpty())
				out.addAll(mapNodes(m.label()));
			else
				out.add(textNode("[" + InlineTokenizer.plainText(m.target()) + "]"));
		}
		case KBD, BTN -> out.add(textNode(InlineTokenizer.plainText(m.target())));
		case MENU, IMAGE, FOOTNOTE, INCLUDE -> {
			// not observable in the golden schema (Oracle: span.menu/span.icon subtree
			// dropped; img/input void; sup.footnote + div#footnotes dropped)
		}
		}
	}

	private static JsonObject textNode(String value) {
		JsonObject o = new JsonObject();
		o.add("kind", new JsonPrimitive("text"));
		o.add("value", new JsonPrimitive(value));
		return o;
	}

	// ---------- normalize (1:1 mirror of the script's normalize; top level only) ----------

	private static JsonArray normalize(JsonArray nodes) {
		List<JsonObject> merged = new ArrayList<>();
		for (JsonElement e : nodes) {
			JsonObject n = e.getAsJsonObject();
			if (isText(n)) {
				JsonObject prev = merged.isEmpty() ? null : merged.get(merged.size() - 1);
				if (prev != null && isText(prev)) {
					prev.add("value", new JsonPrimitive(
							prev.get("value").getAsString() + n.get("value").getAsString()));
					continue;
				}
			}
			merged.add(n);
		}
		for (JsonObject n : merged)
			if (isText(n))
				n.add("value", new JsonPrimitive(collapse(n.get("value").getAsString())));
		List<JsonObject> kept = new ArrayList<>();
		for (JsonObject n : merged)
			if (!isText(n) || !n.get("value").getAsString().isEmpty())
				kept.add(n);
		trimBoundary(kept, true);
		trimBoundary(kept, false);
		JsonArray out = new JsonArray();
		for (JsonObject n : kept)
			out.add(n);
		return out;
	}

	private static void trimBoundary(List<JsonObject> kept, boolean first) {
		if (kept.isEmpty())
			return;
		JsonObject edge = first ? kept.get(0) : kept.get(kept.size() - 1);
		if (!isText(edge))
			return;
		String v = edge.get("value").getAsString();
		v = first ? v.replaceAll("^\\s+", "") : v.replaceAll("\\s+$", "");
		if (v.isEmpty())
			kept.remove(first ? 0 : kept.size() - 1);
		else
			edge.add("value", new JsonPrimitive(v));
	}

	private static boolean isText(JsonObject n) {
		return "text".equals(n.get("kind").getAsString());
	}

	/**
	 * Whitespace collapse mirroring JS \s. ZWSP (U+200B, produced by our em-dash/ellipsis
	 * replacements) is NOT whitespace on either side and survives; U+2009 collapses on both.
	 */
	private static String collapse(String s) {
		return s.replaceAll("[\\p{IsWhite_Space}]+", " ");
	}
}