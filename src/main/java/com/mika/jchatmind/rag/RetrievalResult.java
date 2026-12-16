package com.mika.jchatmind.rag;

public record RetrievalResult(Chunk chunk, double similarity) {}
