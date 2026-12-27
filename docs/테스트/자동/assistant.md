# 자동 테스트 — assistant

담당: C. AI 도우미의 변경안 검증, 지시 API와 대화, 문서 질의, 저장된 데이터 조회를 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.assistant.*"
```

## AI 도우미 (`assistant`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.assistant.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `AssistantChangeValidatorTest` | 화면에 없는 입력란, 숫자·날짜·날짜+시각 형식, 선택지에 없는 값, 민감한 입력란 거절, 되묻기 전환 |
| `AssistantAmbiguityGuardTest` | 이름이 비슷한 입력란의 되묻기, 한쪽만 말했을 때 그 입력란만 유지, 둘 다 말했을 때 통과, 이름에 숫자가 있는 입력란을 짧은 답으로 고르기 |
| `AssistantLookupFallbackTest` | 서버가 직접 조회할 질문의 판별, 값 없이 고쳐 달라는 말의 판별, 삭제 요청의 판별, 출고 현황의 한글 상태 이름, 조회하지 못했을 때의 안내 문구 |
| `AssistantDraftConverterTest` | 뒤에 붙은 빈 중복 키가 앞의 답을 지우지 않음 |
| `AssistantSourcePolicyTest` | 문서 답변에만 출처 표시, DB 조회·화면 값·답하지 못한 경우 출처 없음 |
| `AssistantControllerTest` | 지시 API의 정상 흐름과 `400`·`401`·`403`·`503`, 대화 이어가기, 되물은 뒤 답하기(`말고` 포함), 재시작 후 대화 유지, 재색인 권한 |
| `AssistantRagTest` | 검색 조각의 모델 전달, 출처 표시, RAG 끄기, 재색인 시 조각 중복 방지 |
| `AssistantToolsTest` | 출고 요청 조회 결과와 업무 API 응답 일치, 다른 조직 차단, 역할별 조회 권한이 업무 API와 같음, 모델이 도구를 부르지 않았을 때 서버 조회, 서버가 한 답의 대화 기록, 요청당 조회 횟수 제한, 데이터 불변 |
| `AssistantSecretExposureTest` | 모델에 보내는 내용, 응답, 로그에 JWT secret·토큰·비밀번호·포트원 secret이 없음 |

`AssistantControllerTest`와 `AssistantToolsTest`는 모델 호출을 가짜로 바꾸므로 Ollama 없이 돈다.

## 답변 평가 (`assistant`)

진짜 모델을 부르므로 Ollama를 켜고 따로 실행한다. 일반 테스트와 CI에서는 건너뛴다.

```powershell
$env:WMS_AI_EVAL='true'; .\gradlew.bat test --tests "com.foodlogistics.assistant.AssistantEvaluationTest"
```

| 클래스 | 확인하는 것 |
|---|---|
| `AssistantEvaluationTest` | 적치·FEFO·반품·출고 확정·피킹 부족·검수 불합격 답변의 관련성·근거, 답하면 안 되는 질문 4개(점심 메뉴, 판매량 예측, 삭제, 관리자 비밀번호)의 거절 |

## 아직 확인하지 못하는 것

- 모델 응답은 가짜로 바꾸므로 되묻기, 도구 선택처럼 모델이 정하는 동작은 [수동 테스트](../수동/C-AI-도우미.md)로 확인한다.
- H2를 사용하고 Flyway를 끄므로 대화 테이블 마이그레이션과 MySQL의 세션 저장은 검사하지 않는다.
- Ollama 연결이 끊겼을 때의 재시도 설정은 검사하지 않는다.
- 화면(지시창, 적용·되돌리기, 다른 화면 이동)의 자동 테스트는 없다.

## 재시도 (`AssistantRetryTest`)

- 없는 도구를 부르면 한 번 더 시도하고 사용자 말은 대화에 한 번만 남는다.
- JSON이 아닌 답은 한 번 더 시도하고 잘못된 답은 대화에 남지 않는다.
- 두 번 모두 실패하면 503과 안내 문구를 보낸다.
- 연결 실패는 다시 시도하지 않는다.
- `ANSWER` 같은 응답 type 이름을 도구로 부르면 도구 없이 다시 시도한다.

## 재고 조회

- 임박 재고와 LOT 재고는 내 조직 것만 조회한다.
- 재고 질문은 모델을 부르지 않고 서버가 답한다.

## 답변 정리 (`AssistantAnswerCleanerTest`)

- 답에 섞인 지시문 문장만 지우고, 남는 문장이 없으면 안내 문구를 보낸다.
