# 선택 기능: Spring AI 기반 WMS 문서 질의 RAG

## 목표

WMS 운영자가 “FEFO란 무엇인가?”, “검수 불합격 상품은 어떻게 처리하는가?”, “적치 완료 전 재고 상태는 무엇인가?”와 같은 질문을 입력하면 프로젝트 문서와 운영 규칙을 검색해 근거와 함께 답변한다.

핵심 업무 데이터를 AI가 직접 변경하는 기능은 구현하지 않는다. MVP 이후 시연용·운영 보조용 질의 기능으로만 제공한다.

## 낮춘 구현 범위

### 포함

- `docs/wiki-draft/*.md`와 README를 문서 원본으로 사용
- 문서를 작은 단위로 분할해 VectorStore에 적재
- 질문과 유사한 문서 조각을 Top-K로 검색
- 검색 결과를 Spring AI `ChatClient`의 컨텍스트로 전달
- 답변에 출처 문서명과 관련 Issue 번호 표시
- 검색 결과가 없으면 “문서에서 확인할 수 없다”고 응답
- 질문·응답·출처를 애플리케이션 로그에 남김

### 제외

- 재고 수량 변경
- 입고·출고·반품 API 호출
- 자동 출고 할당이나 의사결정
- 자율 에이전트·Tool Calling
- 대화 기억·개인화
- 운영 DB 전체 임베딩
- 실시간 재고를 근거로 한 답변
- 관리자 승인 없는 업무 처리

## 권장 구조

```text
Markdown 문서
  → DocumentReader
  → 문서 분할
  → EmbeddingModel
  → VectorStore
  → 질문 유사도 검색
  → ChatClient + RAG Advisor
  → 답변 + 출처
```

Spring AI 공식 문서의 `VectorStore`, `QuestionAnswerAdvisor` 또는 `RetrievalAugmentationAdvisor`를 사용한다. 초기 구현에서는 단순한 Naive RAG 흐름과 고정 Top-K 검색만 사용한다.

## 엔터티·DTO

### RagDocument

- `id`
- `sourceName`
- `sourcePath`
- `section`
- `contentHash`
- `indexedAt`

### RagQuestionRequest

- `question`

### RagAnswerResponse

- `answer`
- `sources[]`
- `warning`

## API

- `POST /api/assistant/questions`
  - WMS 문서 기반 질문
- `POST /api/assistant/index/reload`
  - 개발 환경에서 문서 인덱스 재생성
- `GET /api/assistant/sources`
  - 검색 대상 문서 목록

### 답변 원칙

- 검색된 문서에 없는 사실을 추측하지 않는다.
- 재고 수량·상태·출고 가능 여부는 실제 업무 API를 직접 조회하지 않는 한 답변하지 않는다.
- 답변 마지막에 `[출처: ERD.md, #27]` 형식으로 근거를 표시한다.
- 질문 범위를 벗어나거나 근거가 부족하면 추가 확인이 필요하다고 안내한다.

## 모델·환경 정책

- 로컬 개발에서는 Ollama 또는 허용된 외부 모델 중 하나를 선택한다.
- 모델 API 키는 GitHub Secrets와 로컬 환경 변수로 관리한다.
- API 키·질문 원문·문서 원문을 커밋하지 않는다.
- 운영 배포에는 기본 비활성화하고 시연 환경에서만 활성화한다.

## 테스트

- [ ] ERD·API 문서 질문에 관련 문서가 검색됨
- [ ] 적치·FEFO·반품 정책 질문에 관련 Issue가 검색됨
- [ ] 존재하지 않는 내용에 대해 추측하지 않음
- [ ] 검색 출처가 응답에 포함됨
- [ ] 문서 인덱스 재생성이 중복 문서를 만들지 않음
- [ ] 모델 API 오류 시 안전한 오류 응답
- [ ] RAG 기능 장애가 입고·재고·출고 API에 영향을 주지 않음
- [ ] 업무 변경 API가 AI 경로에서 호출되지 않음

## 완료 조건

- [ ] 문서 인덱싱과 질문 API가 동작한다.
- [ ] Top-K 검색 결과와 출처가 확인된다.
- [ ] 근거 없는 답변 차단 정책이 동작한다.
- [ ] 핵심 업무 API와 분리되어 있다.
- [ ] 로컬 시연 절차와 환경 변수 문서가 작성되어 있다.

## 보류 조건

핵심 WMS 기능, 테스트, Wiki·README 문서, Docker·CI/CD·AWS 배포가 완료되지 않았다면 이 기능은 시작하지 않는다.
