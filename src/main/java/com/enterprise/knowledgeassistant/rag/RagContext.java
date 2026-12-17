package com.enterprise.knowledgeassistant.rag;

import java.util.List;

public record RagContext(List<RagContextSource> sources, String serializedContext) {

    public RagContext {
        sources = List.copyOf(sources);
    }

    public boolean isEmpty() {
        return sources.isEmpty();
    }
}
