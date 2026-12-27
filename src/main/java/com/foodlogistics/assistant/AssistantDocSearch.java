package com.foodlogistics.assistant;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantDocSearch {
    private final ObjectProvider<VectorStore> provider;

    // 질문과 가장 비슷한 문서 조각 3개를 찾는다 (RAG가 꺼져 있으면 빈 리스트)
    public List<Document> search(String question) {
        // 저장소를 꺼낸다. RAG가 꺼져 있으면 없으므로 빈 리스트
        VectorStore store = provider.getIfAvailable();
        if (store == null) {
            return List.of();
        }

        SearchRequest request = SearchRequest.builder()
                .query(question)
                .topK(3)
                .build();

        return store.similaritySearch(request);
    }
}
