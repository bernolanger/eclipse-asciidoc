package com.vogella.asciidoc.lsp.server.parser;

import java.util.List;

/**
 * Immutable list of blocks; nested content (examples, sidebars, quotes and includes) carries its
 * own tree. Built once by {@link SharedParser}, then only walked.
 */
public record BlockTree(List<Block> blocks) {

	public BlockTree {
		blocks = List.copyOf(blocks);
	}
}