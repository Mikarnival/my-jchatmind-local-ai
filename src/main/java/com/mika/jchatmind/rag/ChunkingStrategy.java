package com.mika.jchatmind.rag;

import java.util.List;

public interface ChunkingStrategy {
    List<Chunk> chunk(Document document);
}
