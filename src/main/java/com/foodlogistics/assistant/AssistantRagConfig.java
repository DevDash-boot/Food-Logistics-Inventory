package com.foodlogistics.assistant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Configuration
@ConditionalOnProperty(name = "wms.assistant.rag.enabled", havingValue = "true")
public class AssistantRagConfig {
    // 색인 시간 때문에 선별한 문서 목록
    public static final List<String> FILES = List.of("docs/설계/도메인-모델.md",
            "docs/기능/게시판.md", "docs/기능/구독-결제.md", "docs/기능/출고-피킹-절차.md", "README.md");

    private VectorStore store;
    // 지금 저장소에 들어 있는 조각들의 ID. 재색인할 때 옛 조각을 지우는 데 쓴다
    private List<String> ids = List.of();

    // 앱이 켜질 때 저장소를 만들고 문서를 처음 색인한다
    @Bean
    public VectorStore vectorStore(EmbeddingModel embeddingModel) {
        store = SimpleVectorStore.builder(embeddingModel).build();
        ids = addDocuments();
        return store;
    }

    // 문서를 다시 읽는다. 새 조각을 다 넣은 뒤에 옛 조각을 지워서, 실패해도 검색이 비지 않는다
    public synchronized int reload() {
        List<String> oldIds = ids;
        ids = addDocuments();
        if (!oldIds.isEmpty()) {
            store.delete(oldIds);
        }
        return ids.size();
    }

    // 문서를 조각내 저장하고, 저장한 조각들의 ID를 돌려준다
    private List<String> addDocuments() {
        List<String> added = new ArrayList<>();
        try {
            addFiles(added);
        } catch (RuntimeException e) {
            // 중간에 실패하면 이번에 넣은 것만 되돌린다
            if (!added.isEmpty()) {
                store.delete(added);
            }
            throw e;
        }
        log.info("문서 조각 {}개 저장 완료", added.size());
        return added;
    }

    // 문서를 하나씩 읽어 조각내고, 저장한 조각의 ID를 added에 담는다
    private void addFiles(List<String> added) {
        for (String path : FILES) {
            FileSystemResource file = new FileSystemResource(path);

            MarkdownDocumentReaderConfig config = MarkdownDocumentReaderConfig.builder()
                    .withAdditionalMetadata("source", file.getFilename())
                    .build();
            List<Document> chunks = new MarkdownDocumentReader(file, config).get();
            for (Document chunk : chunks) {
                store.add(List.of(chunk));
                added.add(chunk.getId());
            }
            log.info("{} -> 조각 {}개", file.getFilename(), chunks.size());
        }
    }
}
