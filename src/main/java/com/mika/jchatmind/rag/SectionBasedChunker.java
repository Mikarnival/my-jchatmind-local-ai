package com.mika.jchatmind.rag;

import java.util.ArrayList;
import java.util.List;

public class SectionBasedChunker implements ChunkingStrategy {
    @Override
    public List<Chunk> chunk(Document document) {
        if (document.content().isEmpty()) {
            return List.of();
        }
        var sections = SectionIndex.sections(document.content());
        if (sections.isEmpty()) {
            return List.of(SectionIndex.slice(document, "section", 0,
                    document.content().length(), sections));
        }
        List<Chunk> chunks = new ArrayList<>();
        for (int i = 0; i < sections.size(); i++) {
            // Attach the preamble to the first section, preserving every character.
            int start = i == 0 ? 0 : sections.get(i).start();
            chunks.add(SectionIndex.slice(document, "section", start, sections.get(i).end(), sections));
        }
        return List.copyOf(chunks);
    }
}
