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
| `DataIntegrityResponseTest` | 실제 DB 제약 위반의 구분: 길이 초과 `400`, 유니크 키 중복 `409` |
| `ErrorPageAndLocaleTest` | 화면 요청의 에러 화면, 검증 메시지의 한국어 고정 |
| `NotFoundPathResponseTest` | 없는 경로의 `404` 응답 형식 |
| `SwaggerExposureTest` | 기본 프로필에서 Swagger 비노출, `local` 프로필에서 노출 |
| `ErrorCodeDocTest` | `ErrorCode` 전체 값과 API 명세 공통 에러 코드표가 양방향으로 같은지, HTTP 상태가 같은지 |

## 인증·인가 오류 (`common/security`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.security.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `SecurityErrorResponseFormatTest` | 보안 필터에서 만드는 `401`·`403` 응답 형식과 UTF-8 |
| `MutatingApiRoleRuleTest` | 모든 `/api/**` 변경 API(POST·PUT·PATCH·DELETE)가 어느 규칙에도 없는 역할로 호출하면 `403 FORBIDDEN`인지. 역할 규칙이 없어도 되는 API는 예외 목록에 사유와 함께 둔다(공개 API, 인수인계) |
| `RolePermissionDocTest` | API 명세의 역할별 권한표를 읽어 역할 5개로 호출해 허용하지 않은 역할만 `403`인지(명세와 `SecurityConfig` 대조) |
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
| `AllowedSortUsageTest` | `Pageable`을 받는 컨트롤러 파라미터가 모두 `@AllowedSort`를 쓰는지(새 위반 시 실패, 예외 목록은 현재 비어 있음) |
| `HealthControllerTest` | 배포 상태 확인 API |

## Swagger 스키마와 실제 응답 (`common`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.SwaggerResponseSchemaTest"
```

| 클래스 | 확인하는 것 |
|---|---|
| `SwaggerResponseSchemaTest` | `local` 프로필의 `/v3/api-docs` 응답 스키마와 전 파트 API의 실제 응답 필드가 중첩 객체와 목록 첫 항목까지 같은지. 명세에 있는데 호출하지 않은 `/api`와 비어서 비교하지 못한 목록도 실패한다. 대조하지 않는 API, 값이 `null`이면 빠지는 필드, 비어도 되는 목록은 사유와 함께 예외 목록에 둔다. 새 API를 만들면 호출을 추가한다 |

## 마이그레이션 파일 이름 (`common`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.common.MigrationVersionTest"
```

MySQL이 필요한 `MysqlMigrationTest`는 따로 돌린다. 빈 DB를 가리키는 연결 정보를 환경 변수로 준다.

```powershell
$env:SPRING_DATASOURCE_URL="jdbc:mysql://localhost:3307/food_logistics?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8"
$env:SPRING_DATASOURCE_USERNAME="<사용자>"
$env:SPRING_DATASOURCE_PASSWORD="<비밀번호>"
.\gradlew.bat mysqlMigrationTest
```

| 클래스 | 확인하는 것 |
|---|---|
| `MigrationVersionTest` | `db/migration`의 파일 이름이 `V<버전>__<설명>.sql` 형식인지, 버전이 겹치지 않는지(Flyway처럼 끝의 0만 다른 버전도 같은 버전). SQL 내용은 보지 않는다 |
| `MysqlMigrationTest` | MySQL에 마이그레이션 전체를 적용하고(적용 수가 파일 수와 같고 실패 0건) `prod` 프로필의 `ddl-auto: validate`로 엔티티와 스키마가 맞는지. `@Tag("mysql")`라 기본 `test`에서는 빠지고 `.\gradlew.bat mysqlMigrationTest`로 돌린다(`SPRING_DATASOURCE_URL`·`USERNAME`·`PASSWORD` 필요). CI는 `migration-mysql` job이 돌린다 |
| `LockWaitTimeoutMysqlTest` | 다른 요청이 잠근 행을 기다리다 MySQL 기본값 50초가 아니라 약 5초 만에 잠금 실패로 끝나는지. 실행 방법은 `MysqlMigrationTest`와 같다 |

## 아직 확인하지 못하는 것

- 기본 `test`는 H2라 마이그레이션 SQL을 실행하지 않는다. MySQL 적용은 `MysqlMigrationTest`(CI의 `migration-mysql`)가 확인한다. 이 검사는 빈 DB에 처음부터 적용하는 경우만 본다. 이미 쌓인 운영 데이터에 대한 마이그레이션 영향은 확인하지 못한다.
- Swagger 스키마 대조는 출고 흐름 API만 한다. 다른 파트 API는 같은 방식으로 호출을 추가해 넓힌다.
- 권한 규칙 검사는 역할 규칙의 유무와 명세 권한표만 본다. 조직 범위와 작성자 검사는 각 도메인 테스트가 확인한다.

## 시연 데이터 (`demo`)

| 클래스 | 확인하는 것 |
|---|---|
| `DemoDataInitializerTest` | 요청·피킹 작업 생성, 재고 수량과 거래 이력 합계, FEFO 분할, 재실행해도 중복 생성 없음, 당일 출고 마감이 지난 저녁에 실행해도 생성 |
