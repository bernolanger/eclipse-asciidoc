package com.vogella.asciidoc.lsp.server.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.vogella.asciidoc.lsp.server.parser.Block;
import com.vogella.asciidoc.lsp.server.parser.BlockTree;
import com.vogella.asciidoc.lsp.server.parser.InlineNode;
import com.vogella.asciidoc.lsp.server.parser.InlineTokenizer;
import com.vogella.asciidoc.lsp.server.parser.SharedParser;

/**
 * Test-side ASG emitter: serializes the {@link SharedParser} block tree and {@link
 * InlineTokenizer} inline nodes into the AsciiDoc TCK's Abstract Semantic Graph JSON shape
 * (one document object; the vendored tck/&#42;-output.json files are the living examples).
 *
 * <p>What the emitter cannot know from our tree, it does not emit - the comparison in
 * {@link TckBlockInlinePortTest} then skips those fields:
 * <ul>
 * <li>Block positions: our blocks carry line ranges but no columns; block nodes get a
 * location with {@code line} entries only.</li>
 * <li>Inline positions: nodes tokenized from paragraph content map their source offsets
 * back to document line/col; nodes without a document mapping (heading titles, list item
 * principals) carry no location. Listing text is literal content, emitted as one text
 * node with a computed location.</li>
 * <li>The span {@code form} (constrained/unconstrained) is not recorded by the tokenizer.</li>
 * <li>Delimiters are emitted canonically ({@code ----}, {@code ....}, {@code ****}); our
 * Listing/Literal/Sidebar records do not store the delimiter length.</li>
 * </ul>
 *
 * <p>Only the block and inline constructs of the vendored corpus are supported; anything
 * else throws so the port fails loudly instead of silently diverging.
 */
final class TckAsgEmitter {

	private TckAsgEmitter() {
	}

	static JsonObject emit(String input) {
		BlockTree tree = SharedParser.parseUnresolved(input);
		List<Block> blocks = tree.blocks();
		JsonObject doc = new JsonObject();
		doc.addProperty("name", "document");
		doc.addProperty("type", "block");

		int i = 0;
		if (!blocks.isEmpty() && blocks.get(0) instanceof Block.Heading heading && heading.level() == 1) {
			// AsciiDoc header: the leading level-1 title plus the attribute entries directly
			// below it (contiguous by line number - blank lines are not in the tree).
			JsonObject attributes = new JsonObject();
			JsonObject header = new JsonObject();
			header.add("title", inlines(InlineTokenizer.tokenize(heading.title(), Map.of()), null));
			int headerEnd = heading.endLine();
			i = 1;
			while (i < blocks.size() && blocks.get(i) instanceof Block.AttributeEntry entry && !entry.unset()
					&& entry.startLine() == headerEnd + 1) {
				attributes.addProperty(entry.name(), entry.value());
				headerEnd = entry.endLine();
				i++;
			}
			header.add("location", lineLocation(heading.startLine(), headerEnd));
			doc.add("attributes", attributes);
			doc.add("header", header);
		}

		JsonArray body = new JsonArray();
		List<Block> top = new ArrayList<>();
		while (i < blocks.size()) {
			Block block = blocks.get(i);
			if (block instanceof Block.Heading heading && heading.section()) {
				flush(top, body);
				top = new ArrayList<>();
				// A section spans up to the next heading; our tree is flat, the grouping is
				// emitter-side. Only one nesting level occurs in the vendored corpus.
				int j = i + 1;
				while (j < blocks.size() && !(blocks.get(j) instanceof Block.Heading)) {
					j++;
				}
				List<Block> inner = blocks.subList(i + 1, j);
				JsonObject section = new JsonObject();
				section.addProperty("name", "section");
				section.addProperty("type", "block");
				section.addProperty("level", heading.level() - 1);
				section.add("title", inlines(InlineTokenizer.tokenize(heading.title(), Map.of()), null));
				JsonArray sectionBlocks = new JsonArray();
				flush(inner, sectionBlocks);
				section.add("blocks", sectionBlocks);
				int end = heading.endLine();
				for (Block innerBlock : inner) {
					end = Math.max(end, innerBlock.endLine());
				}
				section.add("location", lineLocation(heading.startLine(), end));
				body.add(section);
				i = j;
			} else {
				top.add(block);
				i++;
			}
		}
		flush(top, body);
		if (body.size() > 0) {
			doc.add("blocks", body);
		}
		if (!blocks.isEmpty()) {
			doc.add("location", lineLocation(blocks.get(0).startLine(), blocks.get(blocks.size() - 1).endLine()));
		}
		return doc;
	}

	private static void flush(List<Block> blocks, JsonArray out) {
		for (Block block : blocks) {
			out.add(emitBlock(block));
		}
	}
	private static JsonObject emitBlock(Block block) {
		JsonObject json = new JsonObject();
		json.addProperty("type", "block");
		switch (block) {
		case Block.Paragraph p -> {
			json.addProperty("name", "paragraph");
			if (p.title() != null) {
				json.add("title", inlines(InlineTokenizer.tokenize(p.title(), Map.of()), null));
			}
			json.add("inlines", inlines(InlineTokenizer.tokenize(String.join("\n", p.lines()), Map.of()),
					new LineMap(p.startLine(), p.lines())));
			json.add("location", lineLocation(p.startLine(), p.endLine()));
		}
		case Block.Listing l -> delimited(json, "listing", "----", l.lines(), l.startLine(), l.endLine());
		case Block.Literal l -> delimited(json, "listing", "....", l.lines(), l.startLine(), l.endLine());
		case Block.Sidebar s -> {
			json.addProperty("name", "sidebar");
			json.addProperty("form", "delimited");
			json.addProperty("delimiter", "****");
			JsonArray inner = new JsonArray();
			flush(s.content().blocks(), inner);
			json.add("blocks", inner);
			json.add("location", lineLocation(s.startLine(), s.endLine()));
		}
		case Block.ListBlock list -> {
			json.addProperty("name", "list");
			boolean ul = "ul".equals(list.tag());
			json.addProperty("variant", ul ? "unordered" : "ordered");
			if (ul) {
				json.addProperty("marker", "*");
			}
			JsonArray items = new JsonArray();
			for (Block.Item item : list.items()) {
				if (item.checkbox() != Block.Checkbox.NONE || !item.tails().isEmpty()) {
					throw new UnsupportedOperationException("TCK emitter: list item with checkbox or tails");
				}
				JsonObject li = new JsonObject();
				li.addProperty("name", "listItem");
				li.addProperty("type", "block");
				li.addProperty("marker", "*");
				li.add("principal", inlines(InlineTokenizer.tokenize(item.text(), Map.of()), null));
				items.add(li);
			}
			json.add("items", items);
			json.add("location", lineLocation(list.startLine(), list.endLine()));
		}
		default -> throw new UnsupportedOperationException("TCK emitter: unsupported block " + block);
		}
		return json;
	}

	private static void delimited(JsonObject json, String name, String delimiter, List<String> lines, int startLine,
			int endLine) {
		json.addProperty("name", name);
		json.addProperty("form", "delimited");
		json.addProperty("delimiter", delimiter);
		JsonArray inlines = new JsonArray();
		if (!lines.isEmpty()) {
			// Listing content is literal: one text node, no inline substitution.
			JsonObject text = new JsonObject();
			text.addProperty("name", "text");
			text.addProperty("type", "string");
			text.addProperty("value", String.join("\n", lines));
			text.add("location", textLocation(startLine + 2, endLine, lines.get(lines.size() - 1).length()));
			inlines.add(text);
		}
		json.add("inlines", inlines);
		json.add("location", lineLocation(startLine, endLine));
	}

	private static JsonArray inlines(List<InlineNode> nodes, LineMap map) {
		JsonArray out = new JsonArray();
		for (InlineNode node : nodes) {
			out.add(inlineNode(node, map));
		}
		return out;
	}

	private static JsonObject inlineNode(InlineNode node, LineMap map) {
		JsonObject json = new JsonObject();
		switch (node) {
		case InlineNode.Raw raw -> {
			json.addProperty("name", "text");
			json.addProperty("type", "string");
			json.addProperty("value", raw.text());
			if (map != null && raw.srcStart() >= 0 && raw.srcEnd() > raw.srcStart()) {
				json.add("location", map.location(raw.srcStart(), raw.srcEnd()));
			}
		}
		case InlineNode.Markup markup -> {
			json.addProperty("name", "span");
			json.addProperty("type", "inline");
			json.addProperty("variant", markup.tag());
			json.add("inlines", inlines(markup.children(), map));
			if (map != null && markup.srcStart() >= 0 && markup.srcEnd() > markup.srcStart()) {
				json.add("location", map.location(markup.srcStart(), markup.srcEnd()));
			}
		}
		case InlineNode.Literal literal -> {
			json.addProperty("name", "text");
			json.addProperty("type", "string");
			json.addProperty("value", literal.text());
		}
		case InlineNode.Passthrough pass -> {
			json.addProperty("name", "text");
			json.addProperty("type", "string");
			json.addProperty("value", pass.content());
		}
		default -> throw new UnsupportedOperationException("TCK emitter: unsupported inline node " + node);
		}
		return json;
	}

	/** Maps an offset in a paragraph's joined text to its 1-based document line/col. */
	private static final class LineMap {
		private final int baseLine;
		private final int[] lineStarts;

		LineMap(int baseLine, List<String> lines) {
			this.baseLine = baseLine;
			this.lineStarts = new int[lines.size()];
			int offset = 0;
			for (int k = 0; k < lines.size(); k++) {
				lineStarts[k] = offset;
				offset += lines.get(k).length() + 1;
			}
		}

		JsonArray location(int srcStart, int srcEnd) {
			JsonArray location = new JsonArray();
			location.add(point(srcStart));
			// srcEnd is the exclusive end offset; the TCK's end column is the inclusive
			// 1-based column of the last character, i.e. the point at srcEnd - 1.
			location.add(point(srcEnd - 1));
			return location;
		}

		private JsonObject point(int offset) {
			int idx = 0;
			while (idx + 1 < lineStarts.length && lineStarts[idx + 1] <= offset) {
				idx++;
			}
			JsonObject point = new JsonObject();
			point.addProperty("line", baseLine + idx + 1);
			// 1-based column within the document line.
			point.addProperty("col", offset - lineStarts[idx] + 1);
			return point;
		}
	}

	/** Line-only location (0-based block lines become 1-based; columns are not tracked). */
	private static JsonArray lineLocation(int startLine, int endLine) {
		return textLocation(startLine + 1, endLine + 1, -1);
	}

	private static JsonArray textLocation(int fromLine, int toLine, int toCol) {
		JsonArray location = new JsonArray();
		JsonObject from = new JsonObject();
		from.addProperty("line", fromLine);
		from.addProperty("col", 1);
		location.add(from);
		JsonObject to = new JsonObject();
		to.addProperty("line", toLine);
		if (toCol > 0) {
			to.addProperty("col", toCol);
		}
		location.add(to);
		return location;
	}
}