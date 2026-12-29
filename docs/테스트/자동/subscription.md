# 자동 테스트 — subscription

담당: D. 구독 신청·첫 결제, 해지·철회·환불, 갱신 스케줄러, 구독 상태에 따른 업무 API 접근 제한, 포트원 웹훅 처리를 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다. 포트원 호출은 목(mock)으로 대체하므로 키 없이 실행된다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.*"
```

2026-12-29에 `fix/code-review-majors` 브랜치(`7e6aff4`)에서 실행했다. H2 95건과 MySQL 8.4 2건, 총 97건이며 모두 통과했다. 실패·오류·건너뜀은 각 0건이다.

| 분류 | 건수 | 클래스별 건수 |
|---|---|---|
| 신청·해지·환불 | 35 | `SubscriptionServiceTest` 35 |
| 갱신 스케줄러 | 10 | `SubscriptionRenewalServiceTest` 10 |
| 접근 제한·권한 | 32 | `SubscriptionAccessServiceTest` 8, `SubscriptionAccessApiIntegrationTest` 8, `SubscriptionAccessStateApiIntegrationTest` 6, `SubscriptionRoleSecurityTest` 5, `SubscriptionAccessInterceptorTest` 4, `SubscriptionInterceptorCoverageTest` 1 |
| 웹훅·포트원 | 18 | `PaymentWebhookPaidFlowTest` 8, `PortOneWebhookVerifierTest` 4, `PortOnePaymentTimeTest` 3, `PaymentWebhookServiceTest` 2, `PaymentControllerTest` 1 |
| MySQL | 2 | `SubscriptionRefundMysqlConcurrencyTest` 2 |

## 구독 신청·결제 (`subscription/billing`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.SubscriptionServiceTest"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `SubscriptionServiceTest` | 아래 표 | 35건 통과 |

| 구분 | 확인하는 것 |
|---|---|
| 첫 결제 | 성공·실패와 감사 로그, 실패 후 새 빌링키로 재시도, 잘못된 빌링키·다른 조직의 빌링키 거부, 해지된 구독의 빌링키 재사용, 포트원 시간 초과 시 `503` |
| 금액 불일치 | 신청 중 금액이 다르면 결제 `FAILED`, 다른 빌링키로 재신청 가능. 복구 중 금액이 다르면 새로 청구하지 않고 `FAILED`. 응답에 금액이 없으면 `READY` 유지 |
| `READY` 결제 복구 | 이미 결제됨·실패·처리 중, 포트원에 결제가 없으면 같은 결제 ID로 재요청, 요청 제한(`429`) 시 `READY` 유지, 결과를 모를 때 새 빌링키로 재신청해도 이중 결제 없음 |
| 해지·철회 | 상태 전이와 감사 로그, 재해지 거부, `ACTIVE` 구독의 철회 거부 |
| 환불 | 취소 성공 시 `REFUNDED`, 접수만 되면 `REFUND_PENDING`, 같은 멱등 키로 재요청, 취소 실패 시 `PAID` 복귀 후 재신청, 재환불·7일 경과·업무 사용 후 거부, 다른 조직 결제 `404`, 동시 요청 1회만 처리 |
| 결제수단 변경 | `PAST_DUE`에서만 허용, 갱신 결제 진행 중·다른 조직 거부 |

## 갱신 스케줄러 (`subscription/billing`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.SubscriptionRenewalServiceTest"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `SubscriptionRenewalServiceTest` | 갱신 성공 시 결제 `PAID`와 이용 기간 연장, 첫 갱신 실패 시 `PAST_DUE`, 재시도 성공 시 `ACTIVE` 복귀, 재시도 3회 실패 시 `CANCELLED`, 삭제된 빌링키는 `PAST_DUE`, 포트원 인증 오류는 `PAST_DUE`로 바꾸지 않음, 동시 실행 시 결제 1건, 결제 ID의 고정·유일, 해지 예약 구독의 종료, 갱신 결제 중 해지를 예약해도 결제 기록과 예약 유지 | 10건 통과 |

## 구독 접근 제한 (`subscription/billing`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.SubscriptionAccess*" --tests "com.foodlogistics.subscription.billing.SubscriptionRoleSecurityTest" --tests "com.foodlogistics.subscription.billing.SubscriptionInterceptorCoverageTest"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `SubscriptionAccessServiceTest` | `ACTIVE`·`CANCEL_SCHEDULED` 허용과 기간 만료 시 거부, `PAST_DUE`는 이용 기간 종료 후 3일까지만 허용, 구독 없음·`CANCELLED`·환불 진행 중 거부, 업무 변경 성공 시 마지막 사용 시각 기록 | 8건 통과 |
| `SubscriptionAccessInterceptorTest` | `POST`·`PATCH`·`DELETE`는 구독 검사 후 성공 시 사용 시각 기록, 실패 응답이면 기록하지 않음, `GET`은 검사 생략 | 4건 통과 |
| `SubscriptionAccessApiIntegrationTest` | 구독이 없을 때 입고·재고(삭제·이동·실사 포함)·출고·반품 변경 API 차단, 입고 조회 허용 | 8건 통과 |
| `SubscriptionAccessStateApiIntegrationTest` | 구독 없음·`CANCELLED` 조직의 변경 차단, 조회 허용, `PAST_DUE` 유예 기간 중 변경 허용과 유예 후 차단 | 6건 통과 |
| `SubscriptionInterceptorCoverageTest` | 모든 업무 변경 API에 구독 인터셉터가 적용됨 | 1건 통과 |
| `SubscriptionRoleSecurityTest` | `ORG_ADMIN`이 아닌 사용자의 해지·철회·환불·결제수단 변경·결제 내역 조회 거부 | 5건 통과 |

## 웹훅·포트원 (`subscription/billing`, `subscription/portone`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.subscription.billing.Payment*" --tests "com.foodlogistics.subscription.portone.*"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `PaymentControllerTest` | 웹훅 서명 검증 실패 시 `400` | 1건 통과 |
| `PaymentWebhookServiceTest` | 이미 처리한 이벤트 ID는 무시, 포트원 조회 실패 시 이벤트를 저장하지 않아 재수신 가능 | 2건 통과 |
| `PaymentWebhookPaidFlowTest` | 결제 완료 웹훅의 구독 활성화와 감사 로그, 동시 웹훅 1회 반영, 결제 실패 웹훅, 금액 불일치·DB 상태 불일치 시 상태 유지, 이미 `PAID`인 결제의 웹훅은 `PAST_DUE` 구독을 되돌리지 않음, 취소(`CANCELLED`) 웹훅의 환불 반영과 1회 처리 | 8건 통과 |
| `PortOneWebhookVerifierTest` | 정상 서명, 본문 변조, 서명 헤더 누락, 시크릿 미설정 | 4건 통과 |
| `PortOnePaymentTimeTest` | 포트원 결제 시각의 한국 시간 변환, 값이 없는 시각 | 3건 통과 |

## MySQL에서 확인

`SPRING_DATASOURCE_URL`·`SPRING_DATASOURCE_USERNAME`·`SPRING_DATASOURCE_PASSWORD`를 지정해야 한다.

```powershell
.\gradlew.bat mysqlMigrationTest --tests "*SubscriptionRefundMysqlConcurrencyTest"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `SubscriptionRefundMysqlConcurrencyTest` | 업무 변경이 먼저면 환불 거부, 환불이 먼저면 업무 변경 거부 | 2건 통과 |

## 아직 확인하지 못하는 것

- 실제 포트원 테스트 채널 호출과 `PortOneRestClientGateway`의 요청·응답 변환. 모의 서버로만 확인했다. [수동 테스트](../수동/D-반품-구독-감사.md) D-18
- 스케줄러 자체(`SubscriptionRenewalScheduler`의 주기 실행). 수동 테스트 D-14·D-16에서 간격을 줄여 확인했다
- 갱신 결제의 금액 불일치. 이때는 결제를 `READY`로 두고 다음 실행에서 다시 조회한다
