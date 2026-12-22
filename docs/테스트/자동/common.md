# 자동 테스트 — common

담당: C. 모든 API가 함께 쓰는 응답·예외·인증 오류·페이징 규칙을 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.*"
```

## 예외·응답 (`common/exception`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.exception.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `GlobalExceptionHandlerTest` | 성공 응답 형식, 예외별 상태 코드와 `code`(`400`·`401`·`403`·`404`·`405`·`406`·`409`·`415`·`500`), 검증 오류의 `field` |
| `ErrorPageAndLocaleTest` | 화면 요청의 에러 화면, 검증 메시지의 한국어 고정 |
| `NotFoundPathResponseTest` | 없는 경로의 `404` 응답 형식 |
| `SwaggerExposureTest` | 기본 프로필에서 Swagger 비노출, `local` 프로필에서 노출 |

## 인증·인가 오류 (`common/security`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.security.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `SecurityErrorResponseFormatTest` | 보안 필터에서 만드는 `401`·`403` 응답 형식과 UTF-8 |
| `CorsTest` | 허용 출처의 사전 요청과 노출 헤더, 허용되지 않은 출처·메서드의 `403 CORS_REJECTED`, `401` 응답의 CORS 헤더 |

## 감사 로그 (`common/audit`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.audit.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `AuditLogControllerTest` | 로그인한 조직의 감사 로그만 조회, `ORG_ADMIN`이 아니면 `403` |

## 페이징·상태 확인 (`common/web`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.web.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `ValidatedPageableArgumentResolverTest` | `page`·`size`·`sort` 검증 규칙과 경계값 |
| `HealthControllerTest` | 배포 상태 확인 API |

## 마이그레이션 파일 이름 (`common`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.MigrationVersionTest"
```

| 클래스 | 확인하는 것 |
|---|---|
| `MigrationVersionTest` | `db/migration`의 파일 이름이 `V<버전>__<설명>.sql` 형식인지, 버전이 겹치지 않는지(Flyway처럼 끝의 0만 다른 버전도 같은 버전). SQL 내용은 보지 않는다 |

## 아직 확인하지 못하는 것

- 마이그레이션 SQL이 MySQL에서 실제로 적용되는지는 확인하지 않는다. 파일 이름만 검사한다.

- `@AllowedSort`가 붙지 않은 목록 API에는 페이징 검증이 적용되지 않는다.

## 시연 데이터 (`demo`)

| 클래스 | 확인하는 것 |
|---|---|
| `DemoDataInitializerTest` | 요청·피킹 작업 생성, 재고 수량과 거래 이력 합계, FEFO 분할, 재실행해도 중복 생성 없음 |
