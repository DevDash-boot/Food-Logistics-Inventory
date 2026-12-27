# 자동 테스트 — subscription

담당: D. 구독 신청·첫 결제, 해지·철회·환불, 갱신 스케줄러, 구독 상태에 따른 업무 API 접근 제한, 포트원 웹훅 처리를 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다. 포트원 호출은 목(mock)으로 대체하므로 키 없이 실행된다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.*"
```

2026-12-18에 `main`(PR #136 병합) 코드 기준으로 `JWT_SECRET`에 로컬 테스트 값을 지정하고 `.\gradlew.bat test --offline --tests "com.foodlogistics.subscription.*"`를 실행했다. 총 64건이며 모두 통과했다. 실패·오류·건너뜀은 각 0건이다.

| 분류 | 건수 | 클래스별 건수 |
|---|---|---|
| 신청·해지·환불 | 22 | `SubscriptionServiceTest` 18, `SubscriptionAmountMismatchTest` 4 |
| 갱신 스케줄러 | 6 | `SubscriptionRenewalServiceTest` 6 |
| 접근 제한·권한 | 23 | `SubscriptionAccessServiceTest` 5, `SubscriptionAccessInterceptorTest` 4, `SubscriptionAccessApiIntegrationTest` 6, `SubscriptionAccessStateApiIntegrationTest` 5, `SubscriptionRoleSecurityTest` 3 |
| 웹훅 | 13 | `PaymentControllerTest` 1, `PaymentWebhookServiceTest` 1, `PaymentWebhookPaidFlowTest` 7, `PortOneWebhookVerifierTest` 4 |

## 구독 신청·결제 (`subscription/billing`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.Subscription*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `SubscriptionServiceTest` | 첫 결제 성공·실패와 감사 로그, `READY` 결제의 복구(이미 결제됨·실패·처리 중), 포트원에 결제가 없을 때 같은 결제 ID로 재요청, 요청 제한(`429`) 시 `READY` 유지. 해지·철회(상태 전이와 감사 로그, 이미 해지 예약된 구독의 재해지·`ACTIVE` 구독의 철회 거부). 환불(포트원 취소 성공 시 `REFUNDED`·구독 `CANCELLED`, 취소 접수만 된 경우 `REFUND_PENDING`, 재환불 거부, 다른 조직 결제 `404`, 7일 경과 거부, 결제 후 업무 사용 시 거부, 동시 환불 요청 1회만 처리) |
| `SubscriptionAmountMismatchTest` | 신청 중·복구 중 금액 불일치 시 결제 `FAILED`, 금액 불일치 후 다른 빌링키로 재신청, 일반 결제 실패 후에는 같은 빌링키로만 재시도 |

## 갱신 스케줄러 (`subscription/billing`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.SubscriptionRenewalServiceTest"
```

| 클래스 | 확인하는 것 |
|---|---|
| `SubscriptionRenewalServiceTest` | 갱신 성공 시 결제 `PAID`와 이용 기간 연장, 첫 갱신 실패 시 `PAST_DUE`, `PAST_DUE`에서 재시도 성공 시 `ACTIVE` 복귀, 스케줄러 동시 실행 시 갱신 결제 1건만 생성, 재시도 3회 실패 시 `CANCELLED`, 해지 예약 구독의 기간 종료 후 `CANCELLED` |

## 구독 접근 제한 (`subscription/billing`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.SubscriptionAccess*" --tests "com.foodlogistics.subscription.billing.SubscriptionRoleSecurityTest"
```

| 클래스 | 확인하는 것 |
|---|---|
| `SubscriptionAccessServiceTest` | `ACTIVE`·`CANCEL_SCHEDULED` 허용, `PAST_DUE`는 이용 기간 종료 후 3일까지만 허용, 구독 없음·`CANCELLED` 거부, 업무 변경 성공 시 마지막 사용 시각 기록 |
| `SubscriptionAccessInterceptorTest` | `POST`·`PATCH`·`DELETE`는 구독 검사 후 성공 시 사용 시각 기록, 실패 응답이면 기록하지 않음, `GET`은 검사 생략 |
| `SubscriptionAccessApiIntegrationTest` | 구독이 없을 때 입고·재고(삭제 포함)·출고·반품 변경 API 차단, 입고 조회 허용 |
| `SubscriptionAccessStateApiIntegrationTest` | 구독 없음·`CANCELLED` 조직의 변경 차단, 조회 허용, `PAST_DUE` 유예 기간 중 변경 허용과 유예 후 차단 |
| `SubscriptionRoleSecurityTest` | `ORG_ADMIN`이 아닌 사용자의 해지·철회·환불 거부 |

## 웹훅 (`subscription/billing`, `subscription/portone`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.Payment*" --tests "com.foodlogistics.subscription.portone.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `PaymentControllerTest` | 웹훅 서명 검증 실패 시 `400` |
| `PaymentWebhookServiceTest` | 이미 처리한 이벤트 ID는 무시 |
| `PaymentWebhookPaidFlowTest` | 결제 완료 웹훅의 구독 활성화와 감사 로그, 동시 웹훅 1회 반영, 결제 실패 웹훅, 금액 불일치·DB 상태 불일치 시 상태 유지, 이미 `PAID`인 결제의 웹훅은 `PAST_DUE` 구독을 되돌리지 않음, 환불 취소(`CANCELLED`) 웹훅이 `REFUND_PENDING` 결제를 한 번만 완료 |
| `PortOneWebhookVerifierTest` | 정상 서명, 본문 변조, 서명 헤더 누락, 시크릿 미설정 |

## 아직 확인하지 못하는 것

- 실제 포트원 테스트 채널 호출과 `PortOneRestClientGateway`의 요청·응답 변환. [수동 테스트](../수동/D-반품-구독-감사.md) D-18
- 환불 흐름의 별도 단위 테스트는 `PaymentRefundService` 전용 클래스 없이 `SubscriptionServiceTest`에 있다. 포트원이 취소를 `REQUESTED`로 응답한 뒤 `REFUND_PENDING`을 재요청으로 완료하는 경로는 자동 테스트에서 확인하지 못한다
- 스케줄러 자체(`SubscriptionRenewalScheduler`의 주기 실행)와 포트원 `cancelPayment` 요청·응답 변환
- 구독 접근 제한이 적용되는 모든 경로. 대표 경로(입고·재고·출고·반품)만 확인한다
- MySQL에서의 잠금 동작. 자동 테스트는 H2로 실행한다
