# WMS API 명세 초안

## 공통 규칙

- Base path: `/api`
- JSON 요청·응답 사용
- 목록 API는 `page`, `size`, `sort`를 지원한다.
- 성공 응답은 HTTP 상태 코드와 자원 정보를 반환한다.
- 검증 실패는 `400`, 권한 부족은 `403`, 대상 없음은 `404`, 상태·재고 충돌은 `409`를 사용한다.
- 모든 재고 변경 API는 처리자와 참조 이력을 남긴다.
- 개발 중에는 `local` 프로필에서 Swagger UI(`/swagger-ui.html`)로 API를 확인한다(#69). 기본 프로필과 `docker` 프로필에서는 꺼져 있다. 그룹은 `1-입고`, `2-재고`, `3-출고`, `4-반품`, `5-사용자`, `6-구독`, `7-게시판`이며 영역 패키지 기준이다([코드 컨벤션](코드-컨벤션.md)).
- Swagger UI의 **Authorize**에 JWT를 넣고 호출한다(`Bearer ` 접두어 제외). 가입(`POST /api/organizations`)·로그인(`POST /api/auth/login`)·재발급(`POST /api/auth/refresh`)·로그아웃(`POST /api/auth/logout`)·`/api/health`는 문서에서 인증 제외로 표시하고, 에러 형식은 각 API의 `default` 응답으로 보인다.
- 화면은 React SPA가 따로 배포되며 백엔드는 `/api` REST API만 제공한다([화면 SPA 전환 가이드](../가이드/화면-SPA-전환-가이드.md)).
- `/api/**`는 JWT 인증이 필요하다(#66). 인증 없이 열리는 주소는 아래 "사용자·권한"을 따르고, CSRF는 끈다. 도메인 API의 역할별 권한 검사는 #13에서 적용하며, 적용 현황은 아래 "역할별 권한"을 따른다.
- 다른 출처의 화면(React 개발 서버 등)은 환경 변수 `CORS_ALLOWED_ORIGINS`(쉼표 구분)에 적은 출처만 `/api`를 호출할 수 있다(#94). 기본값은 비어 있고(`local` 프로필만 `http://localhost:5173`), 같은 출처 호출은 영향이 없다. 허용 메서드는 `GET`·`POST`·`PUT`·`PATCH`·`DELETE`, 허용 요청 헤더는 `Authorization`·`Content-Type`·`Idempotency-Key`이며, 화면이 읽을 수 있게 `Authorization`·`Refresh-Token` 응답 헤더를 노출한다. 사전 요청(`OPTIONS`)은 토큰 없이 응답한다.
- 응답·에러 형식(`ApiResponse`·`ErrorResponse`·`PageResponse`)과 공통 에러 코드는 구현되어 있다(#14). 아래 엔드포인트는 기준 설계이며 파트별 Issue에서 구현한다. 구현이 끝난 API는 "요청·응답 예시"에 상세를 적는다.

## 기준 응답 형식

```json
{
  "data": {},
  "message": "성공",
  "timestamp": "2026-12-01T09:00:00+09:00"
}
```

- `data`: 응답 본문. 돌려줄 본문이 없어도 `200`으로 응답하면 `null`이다.
- `message`: 사람이 읽는 처리 결과 문구. 기본값은 `"성공"`이다.
- `timestamp`: 응답 생성 시각. ISO-8601, 서버 시간대(`+09:00`) 오프셋을 포함한다.

### 목록(페이징) 응답

목록 API는 `page`(0부터 시작, 기본 0), `size`(기본 20, 최대 100), `sort`(`필드,asc|desc`)를 받고, `data`에 아래 형식을 담는다.

```json
{
  "data": {
    "content": [],
    "page": 0,
    "size": 20,
    "totalElements": 0,
    "totalPages": 0
  },
  "message": "성공",
  "timestamp": "2026-12-01T09:00:00+09:00"
}
```

- `size`가 최대값을 넘거나 `page`가 음수이면 `400 VALIDATION_FAILED`를 반환한다.
- 허용하지 않은 `sort` 필드도 `400 VALIDATION_FAILED`를 반환한다.
- `sort`는 한 번에 하나만 지정할 수 있다. 둘 이상이면 `400 VALIDATION_FAILED`다. 방향을 생략하면 `asc`로 본다.
- `sort`를 보내지 않으면 API마다 정한 기본 정렬을 따른다.
- API별 허용 `sort` 필드

| API | 허용 필드 |
|---|---|
| `GET /api/inbound-orders` | `id`, `expectedDate`, `createdAt` |
| `GET /api/inbound-orders/quality-holds` | `id`, `createdAt`, `quantity`, `remainingQuantity` |
| `GET /api/inbound-orders/return-to-supplier` | `id`, `returnQuantity`, `processedAt` |
| `GET /api/putaway-tasks` | `id`, `createdAt`, `plannedQuantity`, `remainingQuantity` |
| `GET /api/outbound-orders` | `requestedDate`, `id`, `priority` (`priority,asc`는 상→중→하, `desc`는 하→중→상이고 같으면 납기·요청 번호순) |
| `GET /api/customers` | `name`, `code`, `id` |
| `GET /api/audit-logs` | `createdAt`, `id`, `action`, `targetType` |
| `GET /api/warehouses/{id}/locations` | `code`(기본값), `id`, `storageType`, `capacity` |
| `GET /api/storage-locations` | `code`(기본값), `id`, `storageType`, `capacity`, `usedCapacity`. 정렬에 `id`가 없으면 마지막에 `id,asc`를 추가한다. |
| `GET /api/returns` | `id`, `status` |
| `GET /api/payments` | `id`(기본값, 내림차순), `paidAt`, `amount`, `status` |

## 에러 응답 형식

모든 실패 응답은 아래 형식 하나만 사용한다. 성공 응답과 달리 `data`가 없다.

```json
{
  "code": "VALIDATION_FAILED",
  "message": "요청 값이 올바르지 않습니다.",
  "timestamp": "2026-12-01T09:00:00+09:00",
  "errors": [
    { "field": "quantity", "reason": "1 이상이어야 합니다." }
  ]
}
```

- `code`: 아래 에러 코드표의 코드. 클라이언트는 `message`가 아니라 `code`로 분기한다.
- `message`: 사용자에게 보여줘도 되는 한국어 문구. 내부 구현 정보(SQL, 클래스명, 스택트레이스)를 넣지 않는다.
- `errors`: 필드 단위 검증 실패 목록. 필드 오류가 없으면 빈 배열 `[]`이며 생략하지 않는다.
  - `field`: 요청 본문 필드명, 쿼리 파라미터명 또는 경로 변수명. 이름을 따로 지정한 파라미터는 지정한 이름을, 목록 요소는 `items[0].quantity`처럼 쓴다. 서비스 계층 검증도 메서드·파라미터 이름 없이 필드명만 쓴다
    - 클래스 단위 검증(예: 시작일이 종료일보다 앞서야 함)처럼 특정 필드가 없는 오류는 `field`가 `null`이다
  - `reason`: 해당 필드의 실패 사유. 서버 OS 언어나 요청 `Accept-Language`와 관계없이 한국어로 응답한다(`spring.web.locale: ko_KR` 고정)
- `500`은 `message`를 고정 문구로 응답하고, 상세 원인은 서버 로그에만 남긴다.
- 이 형식은 브라우저 요청을 포함한 모든 요청의 오류에 쓴다. 화면의 오류 표시는 프론트가 처리한다.

### 공통 에러 코드표

| HTTP | code | 사용 상황 |
|---|---|---|
| 400 | `VALIDATION_FAILED` | 필수 값 누락, 형식·범위 오류, 잘못된 페이징·정렬 값 |
| 400 | `INVALID_REQUEST` | JSON 파싱 실패, 파라미터 타입 불일치(검색 조건 객체 포함), 필수 쿼리 파라미터·헤더 누락, 표에 없는 그 밖의 요청 오류 |
| 401 | `UNAUTHORIZED` | access 토큰이 없거나 서명·형식이 잘못된 경우, 또는 비활성 계정의 로그인 요청 |
| 401 | `ACCESS_TOKEN_EXPIRED` | 서명이 유효한 access 토큰 만료. 유효한 refresh 토큰으로 재발급하거나 다시 로그인한다 |
| 401 | `LOGIN_FAILED` | 미등록 ID, 잘못된 비밀번호, 로그인 일시 제한에 동일한 응답을 반환한다 |
| 401 | `REFRESH_TOKEN_INVALID` | refresh 토큰이 없거나 만료됐거나 이미 사용·폐기됨. 다시 로그인해야 한다 |
| 403 | `FORBIDDEN` | 로그인했지만 역할 권한이 없음 |
| 403 | `ADMIN_PASSWORD_MISMATCH` | 역할 변경·계정 비활성화 시 현재 관리자의 비밀번호가 일치하지 않음. 메시지에 연속 실패 횟수와 제한 기준을 표시한다 |
| 403 | `CORS_REJECTED` | 허용되지 않은 출처·메서드·헤더로 `/api`를 호출함 |
| 403 | `SUBSCRIPTION_REQUIRED` | 구독이 유효하지 않아 업무 변경 API를 차단함 |
| 404 | `NOT_FOUND` | 대상 자원이 없음. 다른 조직의 자원도 존재 여부를 숨기려고 `404`로 응답한다 |
| 404 | `NOT_FOUND_USER` | 계정이 존재하지 않음 |
| 405 | `METHOD_NOT_ALLOWED` | 지원하지 않는 HTTP 메서드 |
| 406 | `NOT_ACCEPTABLE` | `Accept`로 요청한 응답 형식(JSON 외)을 만들 수 없음. 본문 없이 상태 코드만 전달될 수 있다 |
| 409 | `CONFLICT` | 중복 등록 등 일반적인 상태 충돌, 서비스 검사를 지나친 DB 무결성 제약 위반. 길이 초과·숫자 범위 초과처럼 DB가 값 자체를 거부하면 `400 VALIDATION_FAILED`다 |
| 409 | `INVALID_STATE` | 현재 상태에서 허용하지 않는 전이(이미 확정된 출고 재확정 등) |
| 409 | `DUPLICATE_REQUEST` | 같은 요청·같은 결제·같은 웹훅 이벤트의 중복 처리 |
| 409 | `INSUFFICIENT_STOCK` | 가용 재고 부족(만료 LOT·다른 요청에 할당된 수량 제외 후) |
| 415 | `MEDIA_TYPE_NOT_SUPPORTED` | 지원하지 않는 요청 본문 형식(`Content-Type`). JSON 본문 API는 `application/json`만 받는다 |
| 429 | `ADMIN_PASSWORD_LOCKED` | 로그인과 관리자 비밀번호 확인을 합산해 연속 5회 실패하면 5번째 실패부터 15분간 관리자 비밀번호 확인이 제한된다 |
| 500 | `INTERNAL_SERVER_ERROR` | 예상하지 못한 서버 오류 |
| 503 | `AI_UNAVAILABLE` | AI 도우미(모델 서버)를 사용할 수 없음 |
| 503 | `PAYMENT_SERVICE_UNAVAILABLE` | 포트원 결제 서비스에 연결할 수 없거나 일시적으로 응답하지 않음 |

- 도메인 전용 코드(예: `EXPIRED_LOT`)는 담당 파트가 필요할 때 이 표에 행을 추가하고, HTTP 상태는 위 상태 규칙(`400/403/404/409`)을 따른다.
- 하나의 `code`는 하나의 HTTP 상태에만 대응한다.
- 인증 필터에서 발생하는 `401`·`403`도 같은 에러 응답 형식으로 응답한다. 인증 진입점·접근 거부 핸들러는 #66(A)에서 구현하고, #13(C)의 권한 검사는 이를 그대로 쓴다.
- 전용 처리가 없는 Spring 표준 요청 오류(필수 헤더 누락 등)도 `500`으로 바꾸지 않는다. Spring이 정한 상태가 `404`·`405`·`406`·`415`이면 위 표의 코드로, 그 밖의 `4xx`(예: 업로드 용량 초과 `413`)는 `400 INVALID_REQUEST`로 응답한다. 새 상태 코드가 필요해지면 이 표에 먼저 추가한다.

### 상태 코드 사용 기준

| 상황 | 상태 코드 |
|---|---|
| 조회·수정·상태 전환 성공 | `200 OK` |
| 등록 성공 | `201 Created` |
| 본문 없는 성공(선택) | `204 No Content`. 쓰지 않아도 되며, 본문이 필요하면 `200`에 `data: null`을 쓴다 |
| 요청 값 검증 실패 | `400` |
| 로그인 필요 | `401` |
| 역할 권한·구독 위반 | `403` |
| 대상 없음 또는 다른 조직의 자원 | `404`(존재 여부를 숨긴다) |
| 지원하지 않는 HTTP 메서드 | `405` |
| 지원하지 않는 응답 형식(`Accept`)·요청 본문 형식(`Content-Type`) | `406`·`415` |
| 상태·재고·중복 충돌 | `409` |
| 서버 내부 오류 | `500` |

## 기준 엔드포인트

### 사용자·권한

#### 가입·로그인·직원 생성 (#66)

2026-12-24 확인. 관리자는 본인 조직의 직원만 생성·조회·변경할 수 있다. 업무별 권한은 아래 역할별 권한 표를 따른다.

| Method | Path | 접근 조건 | 성공 | `data` 필드 |
|---|---|---|---|---|
| POST | `/api/organizations` | 공개 | `201` | `id`, `loginId`, `name`, `organizationId`, `organizationName` |
| POST | `/api/auth/login` | 공개 | `200` | `id`, `loginId`, `name` |
| GET | `/api/users/me` | 로그인 | `200` | `id`, `loginId`, `name`, `organizationId`, `organizationName`, `roleCodes` |
| POST | `/api/users` | `ORG_ADMIN` | `201` | `id`, `loginId`, `name`, `organizationId`, `organizationName`, `roleCodes` |

- **조직 가입**은 조직과 최초 `ORG_ADMIN` 계정을 함께 생성한다. 요청 본문에 `organizationName`, `loginId`, `password`, `name`이 필요하다. 응답의 `id`는 최초 관리자 사용자 ID다. `loginId`, `name`, `organizationName`은 각각 최대 255자다.
- **로그인**은 `loginId`, `password`를 받으며 응답 헤더 `Authorization: Bearer <access 토큰>`과 `Refresh-Token: <refresh 토큰>`을 함께 발급한다. 비밀번호와 토큰은 응답 본문에 포함하지 않는다. 등록되지 않은 로그인 ID 또는 잘못된 비밀번호로 요청하면 `401 LOGIN_FAILED`, 비활성 계정은 `401 UNAUTHORIZED`로 응답한다.
- **로그인 제한**은 계정별로 비밀번호가 연속 5회 틀리면 15분간 적용한다. 제한 중에는 올바른 비밀번호에도 `401 LOGIN_FAILED`를 반환하며 재시도해도 시간이 연장되지 않는다. 성공하거나 제한 시간이 지나면 실패 횟수를 다시 센다. 기존 계정은 4~7자 비밀번호로도 로그인할 수 있다.
- **내 정보 조회**는 JWT의 사용자 ID로 본인 정보만 반환한다. 요청에서 대상 사용자나 조직을 지정할 수 없다.
- **직원 생성**은 `loginId`, `password`, `name`, `roleCodes`를 받는다. 직원은 관리자 JWT의 `organizationId`에 해당하는 조직에 생성된다. `loginId`와 `name`은 각각 최대 255자이고 `roleCodes`에는 역할 코드가 하나 이상 있어야 한다. 코드는 `ORG_ADMIN`, `INBOUND_STAFF`, `INVENTORY_STAFF`, `OUTBOUND_STAFF`, `QUALITY_STAFF`다. 일반 직원이 요청하면 `403 FORBIDDEN`이다.
- 조직 가입과 직원 생성의 비밀번호는 8~72자다. 영문 대소문자, 숫자, ASCII 특수문자를 허용하며 공백은 허용하지 않는다. 특수문자는 선택 사항이다. 입력 제약 위반은 `400 VALIDATION_FAILED`, JSON 파싱 실패나 정의되지 않은 역할 코드는 `400 INVALID_REQUEST`, 중복 로그인 ID는 `409 CONFLICT`다. 로그인 ID는 조직과 무관하게 유일하다.
- **JWT 인증**은 서버 세션 없이 처리한다. 인증이 필요한 요청은 `Authorization: Bearer <access 토큰>`을 보낸다. access 토큰은 HS512로 서명하고 만료 기준은 `jwt.access-token-expiration`의 `30m`이다. 클레임은 `sub`(문자열로 표현한 사용자 ID), `iss`, `iat`, `exp`, `loginId`, `organizationId`, `roles`이며 `roles`에는 `ROLE_` 접두사가 붙는다. 보호된 요청에서 토큰이 없거나 형식·서명이 잘못되면 `401 UNAUTHORIZED`, 서명이 맞고 만료됐으면 `401 ACCESS_TOKEN_EXPIRED`다. 인증·인가 실패에는 공통 `ErrorResponse`를 사용한다.
- **로그아웃** 시 서버에 refresh 토큰 폐기를 요청하고 클라이언트에서 두 토큰을 삭제한다. 이미 발급된 access 토큰은 로그아웃·비활성화·역할 변경 후에도 만료 전까지 기존 권한으로 유효하다.

조직 가입 요청 예시

```json
{"organizationName":"물류센터 A","loginId":"center-admin","password":"Example1234","name":"조직 관리자"}
```

직원 생성 요청 예시

```json
{"loginId":"inbound-worker","password":"Example1234","name":"입고 담당자","roleCodes":["INBOUND_STAFF"]}
```

직원 생성 및 내 정보 조회 응답의 `data` 예시

```json
{"id":2,"loginId":"inbound-worker","name":"입고 담당자","organizationId":1,"organizationName":"물류센터 A","roleCodes":["INBOUND_STAFF"]}
```

#### 토큰 재발급·로그아웃 및 사용자 관리 (#66)

| Method | Path | 접근 조건 | 요청 | 성공 시 `data` |
|---|---|---|---|---|
| POST | `/api/auth/refresh` | access 토큰 불필요 | `{"refreshToken":"<UUID>"}` | `200`, `null`. 로그인과 같은 두 헤더로 새 토큰 전달 |
| POST | `/api/auth/logout` | access 토큰 불필요 | `{"refreshToken":"<UUID>"}` | `200`, `null`. 이미 폐기된 토큰도 성공 |
| GET | `/api/users` | `ORG_ADMIN` | 아래 검색·페이징 조건 | `200`, 사용자 페이지 |
| PATCH | `/api/users/{id}/status` | `ORG_ADMIN` | `{"status":"INACTIVE","adminPassword":"<현재 관리자 비밀번호>"}` 또는 `{"status":"ACTIVE"}` | `200`, `null` |
| PATCH | `/api/users/{id}/roles` | `ORG_ADMIN` | `{"roleCodes":["INBOUND_STAFF","QUALITY_STAFF"],"adminPassword":"<현재 관리자 비밀번호>"}` | `200`, `null`. 전체 역할 교체 |

역할 변경과 계정 비활성화는 요청마다 로그인한 관리자의 비밀번호를 본문에 보낸다. 재활성화는 기존처럼 상태만 전송한다. 직원 생성과 재활성화도 처리 시점에 요청자가 `ACTIVE`인 `ORG_ADMIN`인지 DB에서 다시 확인하므로, 비활성화되거나 역할이 회수된 관리자는 만료 전 토큰이 남아 있어도 `403 FORBIDDEN`이다. 관리자 계정은 인증 토큰에서 결정하며 대상 직원의 비밀번호는 사용하지 않는다.

- 누락·공백은 `400 VALIDATION_FAILED`이며 횟수에 포함하지 않는다. 비밀번호가 틀리면 `403 ADMIN_PASSWORD_MISMATCH`로 거부한다. 관리자 재확인 실패와 잠금 응답의 `message`에는 서버에 기록된 연속 실패 횟수와 제한 기준을 `(1/5)`부터 `(5/5)`까지 표시한다.
- 로그인·역할 변경·비활성화의 연속 실패를 계정별로 합산한다. 5번째 실패부터 15분간 두 변경 요청은 `429 ADMIN_PASSWORD_LOCKED`, 로그인은 `401 LOGIN_FAILED`로 거부한다. 재시도해도 잠금 시간은 연장되지 않는다.
- 로그인이나 관리자 확인을 거친 변경이 성공하면 실패 횟수를 초기화한다. 잠금 종료 후에는 다시 1회부터 센다. 기존 세션으로 조회할 수 있고 변경 대상의 실패 횟수에 영향을 주지 않는다.

- refresh 토큰의 유효기간은 access 토큰과 같은 30분이다. 재발급하면 기존 토큰을 폐기하고 그 시각부터 30분을 다시 센다. 화면은 사용자가 조작할 때(마지막 발급 후 1분이 지났으면) 미리 재발급하므로 30분 동안 조작이 없으면 다시 로그인한다. 새 access 토큰에는 현재 역할을 반영한다. 같은 refresh 토큰으로 동시에 재발급하면 한 건만 성공한다.
- 재발급·로그아웃 본문의 `refreshToken` 누락이나 공백은 `400 VALIDATION_FAILED`다. 재발급 시 미등록·만료·폐기된 토큰은 `401 REFRESH_TOKEN_INVALID`다. 로그아웃은 전달한 토큰만 폐기하고 비활성화는 해당 사용자의 모든 refresh 토큰을 폐기한다.
- 목록은 `keyword`(이름 또는 로그인 ID 부분 일치), `status`, `roleCode`를 선택적으로 조합한다. 역할 조건에 맞는 사용자의 전체 역할을 반환한다. 기본값은 `page=0&size=20&sort=id,asc`다. 크기는 1~100이고 정렬은 `id,asc` 또는 `id,desc`만 허용한다.
- 두 변경 API는 대상이 없거나 다른 조직이면 `404 NOT_FOUND_USER`, 마지막 활성 관리자를 비활성화하거나 관리자 역할을 제거하면 `409 CONFLICT`를 반환한다. 동일한 상태·역할로 재요청하면 성공한다. 빈 역할 목록은 `400 VALIDATION_FAILED`, 중복 역할은 `409 DUPLICATE_REQUEST`다.

`GET /api/users?roleCode=INBOUND_STAFF&status=ACTIVE` 응답의 `data` 예시

```json
{
  "content": [
    {"id": 3, "loginId": "worker", "name": "입고 직원", "status": "ACTIVE", "roleCodes": ["INBOUND_STAFF", "QUALITY_STAFF"]}
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

#### 역할별 권한 (#13)

원칙: 조회(`GET`)는 로그인한 사용자 전체에게 허용하고(사용자 목록과 감사 로그는 `ORG_ADMIN`만), 변경은 담당 역할과 `ORG_ADMIN`만 허용한다. 권한이 없으면 `403 FORBIDDEN`, 인증이 없으면 `401`이다. 다른 조직의 데이터는 역할과 관계없이 접근할 수 없다.

| Method | Path | 허용 역할 | 적용 |
|---|---|---|---|
| POST | `/api/users` | `ORG_ADMIN` | 적용 |
| GET | `/api/users` | `ORG_ADMIN` | 적용 |
| PATCH | `/api/users/{id}/status`, `/api/users/{id}/roles` | `ORG_ADMIN` | 적용 |
| POST | `/api/stocktakes`, `/api/stocktakes/{id}/complete`, `/api/stocktakes/{id}/cancel` | `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/inventory/adjustments` | `ORG_ADMIN` | 적용 |
| POST | `/api/outbound-orders/**` (등록·취소·복사·할당·해제·검수·확정) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| PATCH | `/api/outbound-orders/**` (요청 변경, 수량 수정, 우선순위 변경) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/customers` | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| PATCH | `/api/customers/{id}` (이름·주소 수정) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/customers/{id}/deactivate`, `/api/customers/{id}/activate` | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/picking-tasks/**` (시작·완료·보류 해제) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| POST·DELETE | `/api/picking-waves/**` (묶기·시작·완료·빼기) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/picking-tasks/productivity` (작업자 생산성) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/picking-tasks/productivity/daily` (생산성 일자별 추이) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/picking-tasks/stalled`, `/api/picking-tasks/slow` (소요 시간 이상 감지) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/picking-tasks/short-reasons` (부족 사유 통계) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/picking-tasks/short-stocks` (실사할 재고 조회) | `OUTBOUND_STAFF`, `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/outbound-orders/partial-allocations` (오래된 부분 할당 조회) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/shipping-inspections/fail-reasons` (검수 불합격 사유 통계) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/picking-tasks/assignees` (담당자 후보 조회) | `ORG_ADMIN` | 적용 |
| PATCH | `/api/picking-tasks/{id}/assignee` (담당자 변경) | `ORG_ADMIN` | 적용 |
| PUT | `/api/outbound-settings/cutoff` (당일 출고 마감 시각 변경) | `ORG_ADMIN` | 적용 |
| POST | `/api/lot-recalls/**` (LOT 리콜 등록·해제) | `ORG_ADMIN` | 적용 |
| POST | `/api/returns/**` | `QUALITY_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/audit-logs` | `ORG_ADMIN` | 적용 |
| GET | `/api/inbound-orders`, `/api/inbound-orders/{id}`, `/api/inbound-orders/quality-holds`, `/api/inbound-orders/return-to-supplier` | 로그인 사용자, 본인 조직만 조회 | 적용 |
| POST | `/api/inbound-orders`, `/api/inbound-orders/{id}/cancel`, `/api/inbound-orders/{id}/inspection/start`, `/api/inbound-orders/{id}/inspection/cancel`, `/api/inbound-orders/{id}/inspection`, `/api/inbound-orders/{id}/confirm`, `/api/inbound-orders/{id}/return-to-supplier` | `INBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| PATCH | `/api/inbound-orders/{id}` | `INBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/putaway-tasks`, `/api/putaway-tasks/{id}` | 로그인 사용자, 본인 조직만 조회 | 적용 |
| POST | `/api/putaway-tasks/{id}/start`, `/api/putaway-tasks/{id}/complete`, `/api/putaway-tasks/{id}/hold` | `INBOUND_STAFF`, `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| POST·PATCH·DELETE | `/api/notices/**` (공지 작성·수정·삭제) | `ORG_ADMIN` | 적용 |
| POST·PATCH·DELETE | `/api/handovers/**` (인수인계·댓글) | 로그인 사용자. 글 수정·삭제와 댓글 삭제는 작성자 또는 `ORG_ADMIN` | 적용 |
| POST | `/api/products`, `/api/suppliers`, `/api/warehouses`, `/api/warehouses/{id}/locations`, `/api/product-categories` | `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/inventory/movements` | `INBOUND_STAFF`, `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/inventory/movements/{id}/start`, `/api/inventory/movements/{id}/complete`, `/api/inventory/movements/{id}/cancel` | `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| PATCH | `/api/products/{id}`, `/api/suppliers/{id}`, `/api/warehouses/{id}`, `/api/storage-locations/{locationId}`, `/api/product-categories/{id}` | `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |
| DELETE | `/api/products/{id}`, `/api/suppliers/{id}`, `/api/warehouses/{id}`, `/api/storage-locations/{locationId}`, `/api/product-categories/{id}` | `INVENTORY_STAFF`, `ORG_ADMIN` | 적용 |

- 인수인계는 업무 담당과 관계없이 주고받으므로 "변경은 담당 역할만" 원칙의 예외다. 작성자 검사는 Service에서 한다.
- 입고·재고와 기준정보 변경 API를 추가할 때 `SecurityConfig` 규칙과 이 표를 함께 갱신한다.

### 요청·응답 예시

구현이 끝난 파트는 아래처럼 요청 본문과 `data` 구조를 이 문서에 추가한다. 필드 이름은 [ERD](ERD.md)의 컬럼을 camelCase로 바꾼 것을 쓴다.

출고 요청 등록(`POST /api/outbound-orders`, #8). 조직은 요청 본문이 아니라 로그인 사용자에서 가져온다.

```json
{
  "requestedDate": "2026-12-10T09:00:00",
  "customerId": 1,
  "lines": [
    { "productId": 1, "requestedQuantity": 20 }
  ]
}
```

- `requestedDate`는 출고 일자와 시각을 함께 담는 로컬 날짜시간(`yyyy-MM-ddTHH:mm:ss`, 서버 시간대 기준)이다. 날짜만 보내면 `400`이다.
- `requestedDate`는 신청 시각(`Asia/Seoul` 기준) 기준으로 가장 이른 출고일 이후여야 한다. 조직의 당일 출고 마감 시각(기본 14:00) 전에 신청하면 오늘부터, 마감 시각부터는 내일부터 요청할 수 있다. 그보다 이른 날짜면 `400 VALIDATION_FAILED`다.
- `customerId`(출고처)는 필수다. 없으면 `400 VALIDATION_FAILED`(필드 `customerId`), 같은 조직에 없는 출고처면 `404 NOT_FOUND`, 사용 중지된 출고처면 `400 VALIDATION_FAILED`다.
- 같은 상품은 한 라인으로만 요청한다. 같은 `productId`가 두 번 있으면 `400 VALIDATION_FAILED`다.
- `productId`는 같은 조직에 등록된 상품이어야 한다. 없는 상품이거나 다른 조직의 상품이면 `404 NOT_FOUND`이고, 거래가 중지(`INACTIVE`)되거나 삭제된 상품이면 `400 VALIDATION_FAILED`다. 요청 복사도 같은 규칙을 따른다.
- `requestedQuantity`는 1 이상이어야 하고, 상품은 같은 조직의 활성 상품이어야 한다.
- 응답은 `201 Created`이며 `data`에 `id`, `status`(`REQUESTED` 또는 재고 부족 시 `WAITING_STOCK`), `requestedDate`, `customerId`, `customerName`, `lines`를 담는다. 목록·상세 조회 응답에도 `customerId`, `customerName`이 들어간다. `lines[]`에는 `id`, `productId`, `productName`, `requestedQuantity`가 있고, 상세 조회에는 `availableQuantity`(가용 수량)도 있다.
- 출고 요청 응답의 `sameDayTarget`(boolean)은 마감 시각 전에 등록한 오늘 출고인지를 뜻한다(#9). 등록·복사 때 판정해 저장하고, 수정하거나 마감 시각을 바꿔도 그대로다.
- 출고 요청 상세(`GET /api/outbound-orders/{id}`) 응답의 `inspectionResult`는 최신 출고 검수 결과(`PASSED`·`FAILED`)이며, 검수한 적이 없으면 `null`이다. 상세가 아닌 응답에서는 항상 `null`이다.

출고처 등록(`POST /api/customers`, #8). 같은 조직 안에서 `code`가 겹치면 `409 CONFLICT`다.

```json
{ "code": "C001", "name": "가나마트", "address": "서울시 ..." }
```

- `code`(최대 50자)와 `name`(최대 100자)은 필수, `address`(최대 255자)는 선택이다.
- 응답은 `201 Created`이며 `data`에 `id`, `code`, `name`, `address`, `active`(등록 시 `true`)를 담는다.
- 등록과 수정은 코드·이름·주소의 앞뒤 공백을 지우고 저장한다.
- 출고처 검색(`GET /api/customers?keyword=&active=&page=&size=`)은 `keyword`로 이름·코드 일부를 찾고, 결과를 페이지 응답으로 돌려준다.

출고처 수정·사용 중지(#8). 모두 응답은 `200 OK`이고 `data`는 등록 응답과 같은 구조다.

- `PATCH /api/customers/{id}`는 이름과 주소를 수정한다. 본문은 `{ "name": "새 출고처", "address": "부산" }`이고 `name`은 필수(최대 100자), `address`는 선택(최대 255자)이다. 코드는 바꿀 수 없다. 이름이 비면 `400 VALIDATION_FAILED`다.
- `POST /api/customers/{id}/deactivate`는 출고처를 사용 중지(`active=false`)한다. 이미 만든 출고 요청은 그대로 두고, 이 출고처로 새 출고 요청을 등록·복사하거나 요청의 출고처를 바꾸는 것만 `400 VALIDATION_FAILED`로 막는다. 이미 중지된 출고처면 `409 INVALID_STATE`다.
- `POST /api/customers/{id}/activate`는 다시 사용한다. 이미 사용 중이면 `409 INVALID_STATE`다.
- 사용 중지된 출고처도 이름·주소를 수정할 수 있다. 없는 출고처나 다른 조직의 출고처는 `404 NOT_FOUND`, 다른 담당 역할은 `403 FORBIDDEN`이다.
- 등록·수정·사용 중지·다시 사용은 감사 로그를 남긴다. 수정은 이전 값과 새 값을 요약에 담는다.

출고 요청 상품 수량 수정(`PATCH /api/outbound-orders/{id}/lines/{lineId}`, #8).

```json
{ "requestedQuantity": 30 }
```

- `REQUESTED`·`WAITING_STOCK` 상태에서만 수정할 수 있다. 할당 이후(`ALLOCATED`부터)나 `CANCELLED`이면 `409 INVALID_STATE`다.
- 부분 할당으로 `WAITING_STOCK`이어도 `ALLOCATED` 할당이 남아 있으면 `409 INVALID_STATE`다. 먼저 `release`로 할당을 해제해야 수정할 수 있다. (#6)
- `requestedQuantity`는 1 이상이어야 한다(`400 VALIDATION_FAILED`).
- 수정 후 모든 상품의 가용 재고를 다시 판단해 충분하면 `REQUESTED`, 하나라도 부족하면 `WAITING_STOCK`으로 맞춘다.
- 판단 순서는 다음과 같다. ① 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다. ② 요청 상태가 수정 불가(`ALLOCATED` 이후·`CANCELLED`)이면 라인 존재 여부와 관계없이 `409 INVALID_STATE`다. ③ 요청 상태가 수정 가능한데 `lineId`가 없으면 `404 NOT_FOUND`다.
- 응답은 `200 OK`이며 `data`는 등록 응답과 같은 구조다.

출고 요청 취소(`POST /api/outbound-orders/{id}/cancel`, #8). 요청 본문은 선택이고, 보내면 취소 사유를 기록한다.

```json
{ "reason": "CUSTOMER_REQUEST", "memo": "출고처 요청으로 취소" }
```

- `reason`은 본문을 보내면 필수이고 `CUSTOMER_REQUEST`(출고처 요청), `DUPLICATE_ORDER`(중복 요청), `WRONG_ENTRY`(입력 오류), `OUT_OF_STOCK`(재고 부족), `OTHER`(기타) 중 하나다. 없거나 없는 값이면 `400`이다. `OTHER`는 `memo`가 필수다(`400 VALIDATION_FAILED`). `memo`는 500자 이하다.
- 본문 없이 취소하면 사유 없이 취소하고 `cancelReason`·`cancelMemo`는 `null`이다.
- `REQUESTED`·`WAITING_STOCK` 상태에서만 취소할 수 있고, 취소하면 `CANCELLED`가 된다. 그 밖의 상태(이미 취소된 요청 포함)는 `409 INVALID_STATE`다.
- 부분 할당으로 `WAITING_STOCK`이어도 `ALLOCATED` 할당이 남아 있으면 취소할 수 없고 `409 INVALID_STATE`다. 먼저 `release`로 할당을 해제해야 한다. (#6)
- 취소된 요청은 수정·할당(#6)할 수 없다.
- 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다.
- 응답은 `200 OK`이며 `data`는 등록 응답과 같은 구조이고 `cancelReason`, `cancelMemo`가 포함된다. 감사 로그 `OUTBOUND_CANCELLED`에 사유와 메모를 남긴다.

출고 요청 변경(`PATCH /api/outbound-orders/{id}`, #8). 접수 상태에서 요청일·출고처·우선순위·상품 수량을 한 번에 바꾼다.

```json
{
  "requestedDate": "2026-12-28T09:00:00",
  "customerId": 2,
  "priority": "HIGH",
  "lines": [ { "lineId": 1, "requestedQuantity": 30 } ]
}
```

- 모든 값이 선택이고 보내지 않은 값과 상품은 바꾸지 않는다. 바꿀 값이 하나도 없으면 `400 VALIDATION_FAILED`다.
- 한 트랜잭션에서 저장하므로 하나라도 실패하면 아무것도 바뀌지 않는다.
- `lines`의 `requestedQuantity`는 1 이상이어야 하고, 같은 `lineId`를 두 번 보내면 `400 VALIDATION_FAILED`, 이 요청에 없는 `lineId`면 `404 NOT_FOUND`다.
- `REQUESTED`·`WAITING_STOCK` 상태에서만 바꿀 수 있고, 그 밖의 상태나 `ALLOCATED` 할당이 남아 있으면 `409 INVALID_STATE`다. 요청이 없거나 다른 조직이면 `404 NOT_FOUND`다.
- 요청일은 등록과 같은 규칙이다. 가장 이른 출고일보다 이르면 `400 VALIDATION_FAILED`다. 출고처는 같은 조직의 사용 중인 출고처여야 한다(없으면 `404`, 사용 중지면 `400 VALIDATION_FAILED`).
- 바꾼 뒤 가용 재고를 다시 판단해 `REQUESTED` 또는 `WAITING_STOCK`으로 맞춘다. 응답은 `200 OK`이며 `data`는 등록 응답과 같은 구조다.
- 할당한 뒤에는 이 API로 우선순위도 바꿀 수 없다. `PATCH /api/outbound-orders/{id}/priority`를 쓴다.
- 감사 로그는 바꾼 항목마다 남긴다. 요청일·출고처는 `OUTBOUND_UPDATED`, 수량은 상품마다 `OUTBOUND_LINE_QUANTITY_CHANGED`, 우선순위는 `OUTBOUND_PRIORITY_CHANGED`다.

출고 요청 복사(`POST /api/outbound-orders/{id}/copy`, #8). 지난 요청과 같은 출고처·상품·수량·우선순위로 새 요청을 만든다.

```json
{ "requestedDate": "2026-12-28T09:00:00" }
```

- 본문은 선택이다. `requestedDate`를 생략하면 지금 요청할 수 있는 가장 이른 출고일(당일 출고 마감 시각 전이면 오늘, 이후면 내일)의 0시로 정한다. 보낸 요청일은 등록과 같은 규칙이고 어기면 `400 VALIDATION_FAILED`다.
- 취소·출고 완료된 요청도 복사할 수 있고 원본은 바꾸지 않는다. 출고처는 사용 중이어야 하고(중지됐으면 `400 VALIDATION_FAILED`), 상품은 다시 조회한다. 원본이 없거나 다른 조직이면 `404 NOT_FOUND`다.
- 새 요청은 재고를 판단해 `REQUESTED` 또는 `WAITING_STOCK`이고, 응답은 `201 Created`이며 `data`는 등록 응답과 같은 구조다. 감사 로그 `OUTBOUND_REQUESTED`에 "출고 요청 복사, 원본 {번호}"를 남긴다.

출고 요청 등록의 출고처(`customerId`, 필수)와 출고처 등록·검색 API는 구현되어 위 구현 예시에 반영했다(#8).

출고 현황 요약(`GET /api/outbound-orders/summary`, #8)은 구현되었다.

- 로그인한 사용자가 역할과 관계없이 자기 조직의 건수를 조회한다. 요청 파라미터는 없다.
- `statusCounts`는 모든 출고 요청 상태를 키로 갖고, 건수가 없는 상태는 `0`이다.
- `todayScheduled`는 출고 요청일이 오늘(Asia/Seoul, 00:00 이상 다음 날 00:00 미만)이고 `SHIPPED`·`CANCELLED`가 아닌 요청의 건수다.
- `overdue`는 출고 요청일이 오늘 0시 이전이고 `SHIPPED`·`CANCELLED`가 아닌 요청의 건수다. 목록의 `dueFilter=OVERDUE`와 같은 기준이다.
- 응답은 `200 OK`이며 `data`는 다음과 같다.

```json
{
  "statusCounts": {
    "REQUESTED": 3, "WAITING_STOCK": 1, "ALLOCATED": 2, "PICKING": 1,
    "INSPECTING": 0, "SHIPPED": 12, "CANCELLED": 0
  },
  "todayScheduled": 5,
  "overdue": 2
}
```

LOT별 출고처 추적(`GET /api/outbound-orders/lot-trace?lotId=`, #8)은 구현되었다.

- 로그인한 같은 조직 사용자는 역할과 관계없이 조회할 수 있다. 없는 LOT이거나 다른 조직의 LOT이면 `404 NOT_FOUND`, `lotId`가 없거나 숫자가 아니면 `400`이다.
- 출고 확정(`SHIPPED`)된 건만 출고 요청별로 한 건씩, 출고일 최신순으로 돌려준다. 출고 내역이 없으면 `shipments`는 빈 배열이다.
- `quantity`는 할당 수량이 아니라 실제 피킹 수량이다. 한 출고 요청에서 같은 LOT가 여러 위치에서 나가면 합산하고, 하나도 피킹하지 못한 출고는 제외한다.
- 응답은 `200 OK`이며 `data`는 다음과 같다.

```json
{
  "lotId": 3,
  "lotNumber": "L20261201",
  "shipments": [
    { "outboundOrderId": 1, "customerId": 2, "customerName": "가나마트", "quantity": 20, "shippedAt": "2026-12-10T15:00:00" }
  ]
}
```

### 기준정보

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/suppliers` | 거래처 등록 |
| GET | `/api/suppliers` | 거래처 목록 |
| PATCH | `/api/suppliers/{id}` | 거래처 이름·상태 수정 |
| DELETE | `/api/suppliers/{id}` | 거래처 논리 삭제 |
| POST | `/api/products` | 상품 등록 및 카테고리·유통기한 정책 지정 |
| GET | `/api/products` | 상품 목록(`categoryGroup` 대분류, `categoryId` 상세 카테고리 필터) |
| GET | `/api/products/{id}` | 상품 상세 |
| PATCH | `/api/products/{id}` | 상품 이름·상태·카테고리·유통기한 정책 수정 |
| DELETE | `/api/products/{id}` | 상품 논리 삭제 |
| POST | `/api/warehouses` | 물류센터 등록 |
| GET | `/api/warehouses?page=0` | 창고 코드 오름차순 목록, 페이지당 기본 20건(`size` 1~100) |
| PATCH | `/api/warehouses/{id}` | 창고 이름·상태 수정 (`{"name":"새 창고명"}`) |
| DELETE | `/api/warehouses/{id}` | 창고 논리 삭제 |
| GET | `/api/warehouses/{id}/locations` | 보관 위치 목록 |
| POST | `/api/warehouses/{id}/locations` | 보관 위치 등록 |
| PATCH | `/api/storage-locations/{locationId}?warehouseId={warehouseId}` | 보관 위치 코드·사용 여부 수정 |
| DELETE | `/api/storage-locations/{locationId}?warehouseId={warehouseId}` | 보관 위치 논리 삭제 |
| POST | `/api/product-categories` | 상세 카테고리 등록 |
| GET | `/api/product-categories?categoryGroup=DAIRY` | 지정 대분류의 상세 카테고리 목록, 이름 오름차순 |
| PATCH | `/api/product-categories/{id}` | 상세 카테고리 이름 수정 |
| DELETE | `/api/product-categories/{id}` | 상품이 참조하지 않는 상세 카테고리 삭제 |
| GET | `/api/storage-locations` | 창고·보관 유형·사용 여부로 보관 위치 검색(#29) |

#### 기준정보 상태와 논리 삭제 (#4)

- 상품·거래처·창고의 등록·조회·수정 응답은 `status`에 상태 코드를 담는다. 신규 상품의 기본 상태는 `INACTIVE`이고, 거래처와 창고는 `ACTIVE`다.
- 상품·거래처·창고 PATCH에는 `{"status":"INACTIVE"}` 또는 `{"status":"ACTIVE"}`를 보낼 수 있다. 상태를 생략하면 기존 값을 유지한다. `{"status":"DELETED"}` 요청은 `400`으로 거절한다.
- 보관 위치는 등록·조회·수정 응답에 `active`를 제공하고, PATCH에서 `{"active":false}` 또는 `{"active":true}`로 사용 여부를 바꾼다. 신규 보관 위치의 `active`는 `true`다.
- 상품·거래처·창고·보관 위치의 DELETE는 요청 본문 없이 호출한다. 성공하면 저장된 행의 상태를 `DELETED`로 바꾸고 `204 No Content`를 반환한다. 보관 위치 삭제의 `warehouseId` 쿼리 파라미터는 필수다.
- 일반 목록은 `DELETED`를 제외하고 `INACTIVE`는 포함한다. 삭제된 대상의 재삭제·수정, 삭제된 상품의 상세 조회, 삭제된 창고의 보관 위치 목록·등록은 `404`다.
- 상품 삭제 시 해당 상품의 모든 LOT·보관 위치를, 보관 위치 삭제 시 해당 위치의 모든 LOT를 검사한다. 가용·할당·격리 수량 중 하나라도 양수이면 `409 CONFLICT`를 반환하고 상태를 유지한다. (#161)
- `DELETE /api/products/{id}`는 위치 재고가 0이어도 아래 두 조건을 추가로 확인한다. 상품의 진행 중 입고, 미처리 격리, 위치 재고를 순서대로 검사해 처음 걸린 사유를 반환한다. (2026-12-29 확인)

  | 삭제 차단 조건 | 응답 |
  |---|---|
  | 같은 조직의 입고 상세에 해당 상품이 있고 주문 상태가 `REQUESTED`, `INSPECTING`, `PASSED`, `PARTIAL_PASSED`, `PUTAWAY_PENDING` 중 하나 | `409 CONFLICT` · 입고가 진행 중인 상품은 삭제할 수 없습니다. |
  | 해당 상품의 LOT에 `HELD` 상태이고 `remainingQuantity > 0`인 격리 건이 있음 | `409 CONFLICT` · 격리 재고가 남아 있는 상품은 삭제할 수 없습니다. |

  입고 요청 취소나 품목 교체 후에는 남은 입고 건을 다시 확인한다. 전량 불합격 후에도 격리 잔량이 있으면 삭제를 거부한다. 진행 중 입고, 격리 잔량, 위치별 잔여 재고가 모두 없으면 `204`이며 이후 상품 상세 조회는 `404`다.
- 삭제되지 않은 보관 위치가 하나라도 있으면 창고 삭제는 `409`다. 논리 삭제한 행도 SKU·코드의 기존 중복 검사에 포함된다.

#### 상품 카테고리 (#4)

- 대분류 코드는 `AGRICULTURE`, `LIVESTOCK`, `SEAFOOD`, `DAIRY`, `PROCESSED_FOOD`, `UNCATEGORIZED`다. 보관 유형은 상품 등록에서 별도로 지정한다.
- 상세 등록 요청은 `{"categoryGroup":"DAIRY","name":"요거트류"}` 형식이고, 이름 수정 요청은 `{"name":"발효유"}` 형식이다. 등록·목록·수정 응답 항목은 `id`, `categoryGroup`, `name`이다. 같은 조직·대분류 내 이름 중복은 `409`다.
- 상품 등록·수정에서 `categoryId`를 지정하면 로그인 조직의 상세 카테고리를 연결하고 그 대분류를 사용한다. 함께 보낸 `categoryGroup`이 상세의 대분류와 다르면 `400`이다. 해당 조직에서 상세 ID를 찾지 못하면 `404`다.
- 두 필드를 모두 생략하면 등록은 `UNCATEGORIZED`를 적용하고 수정은 기존 분류를 유지한다. 대분류만 지정하면 상세 연결을 비운다. 상품 등록·조회·수정 응답에 `categoryGroup`, `categoryId`, `categoryName`을 포함하며, 상세 미지정 시 ID와 이름은 `null`이다.
- 상세 삭제 요청의 본문은 비워 둔다. 로그인 조직에서 대상을 찾지 못하면 `404`, 상품이 참조 중이면 `409`, 삭제 성공은 본문 없는 `204`다. 삭제 후 같은 조직과 대분류에서 같은 이름을 다시 등록할 수 있다.

#### 상품 목록 필터 (#4)

- `GET /api/products`는 로그인 조직의 상품 중 `ACTIVE`와 `INACTIVE`를 조회한다. `categoryGroup`과 `categoryId`는 선택 사항이며, 둘 다 생략하면 미분류를 포함한 전체 목록을 반환한다.
- 대분류만 지정하면 해당 대분류의 모든 하위 상세 카테고리 상품과 상세 미지정 상품을 함께 조회한다. 두 조건을 함께 지정하면 모두 일치하는 상품만 반환한다.
- 해당 조직에 없는 상세 카테고리 ID를 지정하거나 대분류와 상세 카테고리가 서로 맞지 않으면 `200`과 빈 `data.content`를 반환한다. 유효하지 않은 대분류 코드, 0 이하의 `categoryId`, 음수 `page`는 `400`이다.
- `page`는 0부터 시작하며 기본값은 0이다. 페이지당 20건으로 고정한다. `sort`는 `ID`(기본값, 내림차순), `SKU` 또는 `NAME`(오름차순)을 지원한다. SKU나 상품명이 같으면 상품 ID 오름차순으로 정렬한다.

| 요청 예시 | 조회 대상 |
|---|---|
| `GET /api/products?categoryGroup=DAIRY` | 유제품 전체 |
| `GET /api/products?categoryId=1` | 상세 카테고리 ID가 1인 상품 |
| `GET /api/products?categoryGroup=DAIRY&categoryId=1&sort=NAME&page=0` | 유제품 중 상세 카테고리 ID가 1인 상품을 상품명순으로 조회한 첫 페이지 |
| `GET /api/products?categoryGroup=UNCATEGORIZED` | 대분류가 미분류인 상품 |

### 입고·검수

입고 화면 개발자와 검수 담당자를 위한 #2·#3 API 호출 및 검증 기준이다(2026-12-18 확인). 경로의 `{id}`에는 입고 요청 번호 `inboundOrderId`를 쓴다. 수정·검수 본문에는 최신 조회 응답의 각 `inboundLineId`를 사용한다.

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/inbound-orders` | 201 · 입고 요청과 상품별 상세항목 등록 |
| GET | `/api/inbound-orders` | 200 · 조직별 목록, 상태·거래처 검색 |
| GET | `/api/inbound-orders/{id}` | 200 · 상품별 검수 결과와 LOT 조회 |
| PATCH | `/api/inbound-orders/{id}` | 200 · 검수 전 거래처·예정일 변경 및 품목 추가·수정·삭제 |
| POST | `/api/inbound-orders/{id}/cancel` | 200 · 검수 전 입고 요청 취소 |
| POST | `/api/inbound-orders/{id}/inspection/start` | 200 · 상품 도착 확인 후 검수 시작, 본문 없이 호출 |
| POST | `/api/inbound-orders/{id}/inspection/cancel` | 200 · 검수 결과 저장 전 검수 시작 취소, 본문 없이 호출 |
| POST | `/api/inbound-orders/{id}/inspection` | 200 · 검수 중인 요청의 LOT별 판정 저장 및 LOT 생성, 불합격 수량 자동 격리 |
| POST | `/api/inbound-orders/{id}/confirm` | 200 · 합격분만 적치 대기 전환 |
| GET | `/api/inbound-orders/quality-holds` | 200 · 입고 불합격 격리 잔량 조회 |
| POST | `/api/inbound-orders/{id}/return-to-supplier` | 200 · 거래처 부분·전량 반송 즉시 확정 |
| GET | `/api/inbound-orders/return-to-supplier` | 200 · 거래처 반송 기록 조회 |

#### 등록 및 조회

같은 조직의 활성 거래처와 활성 상품을 사용한다. 신규 상품의 기본값은 `INACTIVE`이므로 등록 전에 활성화한다. `expectedDate`는 오늘 이후(오늘 포함), `inboundLines`는 한 건 이상, `expectedQuantity`는 양의 정수다. 예시 날짜와 ID는 실행 환경에 맞춰 바꾼다.

```json
{
  "supplierId": 1,
  "expectedDate": "2026-12-17",
  "inboundLines": [
    { "productId": 1, "expectedQuantity": 100 },
    { "productId": 2, "expectedQuantity": 50 }
  ]
}
```

- 등록 응답의 `data`에는 `inboundOrderId`, `supplierId`, `supplierName`, `expectedDate`, `status`(`REQUESTED`), `lines`가 있다. 각 항목은 `inboundLineId`, `productId`, `productName`, `expectedQuantity`, `receivedQuantity`(초기 `null`)를 담는다.
- 목록 예시인 `GET /api/inbound-orders?status=REQUESTED&supplierId=1&page=0&size=10&sort=id,desc`에서 모든 조건은 선택 사항이다. 기본값은 0페이지, 20건, 입고 번호 내림차순이다. `data.content[]`에 `inboundOrderId`, `supplierName`, `status`, `expectedDate`, `createdAt`, `lineCount`(상세항목 수)를 반환한다.
- 상세 응답은 주문 정보와 `createdAt`, `lineDetailRes[]`를 반환한다. 각 항목은 등록 시 상품 정보에 `inspectionId`, `inspectorId`, `inspectorName`, `passQuantity`, `failQuantity`, `result`, `temperature`, `manufactureDate`, `expirationDate`, `reason`, `lotId`, `lotNumber`를 더한다. 검수 전에는 검수 정보와 LOT 정보가 `null`이다. 검수 후에는 LOT마다 한 행을 반환한다. `lotReceivedQuantity`는 해당 LOT 실수량이고 `receivedQuantity`는 같은 상세항목의 전체 실수량으로 각 행에 반복된다.

#### 검수 전 수정·취소

`PATCH /api/inbound-orders/{id}`에는 변경할 필드만 보낸다. 아래 예시는 상세 1의 예정 수량을 42개로 바꾸고, 상세 2를 삭제하면서 상품 4를 25개 추가한다. 성공 시 등록과 같은 응답 형식으로 변경 후 전체 품목을 반환한다.

```json
{
  "supplierId": 2,
  "expectedDate": "2026-12-20",
  "updateLines": [{"inboundLineId": 1, "expectedQuantity": 42}],
  "deleteLineIds": [2],
  "addLines": [{"productId": 4, "expectedQuantity": 25}]
}
```

- `updateLines`는 기존 상세항목의 예정 수량만 변경한다. `inboundLineId`와 양수인 `expectedQuantity`가 모두 필요하다. `productId`는 수정 필드가 아니며 수량과 함께 보내도 무시된다.
- 상품 교체 시 같은 요청에서 `deleteLineIds`에 기존 상세 ID를 넣고 `addLines`에 새 상품 ID와 예정 수량을 보낸다. 교체 후 새 상세 ID가 발급되므로 응답의 `lines` 또는 최신 상세 조회 결과로 검수한다.
- 거래처를 실제로 변경할 때와 새 상품을 추가할 때는 같은 조직의 활성 거래처·상품을 사용한다. 기존 거래처 ID를 그대로 보내면 활성 여부를 다시 검사하지 않는다. 변경할 예정일은 오늘 이후(오늘 포함)여야 한다.
- 변경할 내용이 없거나, 다른 입고건의 상세 ID가 포함되거나, 같은 상세 ID를 중복 지정하거나 수정과 삭제에 함께 쓰면 `400 VALIDATION_FAILED`로 전체 요청을 거부한다. 변경 후 품목이 하나 이상 남아야 한다.
- `POST /api/inbound-orders/{id}/cancel`은 본문 없이 호출한다. 상세항목을 유지하고 입고 상태를 `CANCELLED`로 바꾼다. 수정과 취소는 `REQUESTED`에서만 가능하며 검수가 시작됐거나 이미 취소된 경우 `409 INVALID_STATE`를 반환한다.

#### 검수

입고 화면 개발자와 검수 담당자가 참고할 일부 품목 미도착 처리 규칙(#174)은 2026-12-29에 로컬 MySQL에서 확인했다.

입고 담당자 또는 조직 관리자가 실제 상품 도착을 확인한 후 `POST /api/inbound-orders/{id}/inspection/start`를 먼저 호출한다. 요청 본문은 없으며 성공하면 `200`과 `data: null`을 반환한다. `REQUESTED`에서만 시작할 수 있고, 시작 시점부터 수정·취소가 차단된다. 시작한 사용자와 처리 시각을 감사 이력에 기록한다.

- 대기 목록은 `GET /api/inbound-orders?status=REQUESTED`, 진행 목록은 `GET /api/inbound-orders?status=INSPECTING`으로 조회한다. 화면을 닫아도 결과 저장 전까지 검수 중 상태를 유지한다.
- 결과 저장은 `INSPECTING`에서만 가능하다. 시작 전 저장, 중복 시작·저장은 `409 INVALID_STATE`다. 결과 검증 실패 시 검수 중 상태를 유지한다.
- 잘못 시작했거나 상품이 도착하지 않았으면 `POST /api/inbound-orders/{id}/inspection/cancel`로 되돌린다. `INSPECTING`에서만 가능하고 `REQUESTED`로 돌아가 수정·취소할 수 있다. 결과를 저장한 뒤에는 `409 INVALID_STATE`다.
- 기존 입고에 이미 삭제된 상품이 있으면 검수 시작과 결과 저장 모두 `409 INVALID_STATE`로 거부하며 `message`에 해당 상품 코드(SKU)를 표시한다. 시작 실패 시 `REQUESTED`, 저장 실패 시 `INSPECTING`을 유지한다. 검수·LOT는 생성되지 않는다. 이미 검수 중이면 `POST /api/inbound-orders/{id}/inspection/cancel`로 검수 시작을 취소한다. `REQUESTED` 상태에서 해당 품목을 교체하거나 입고 요청을 취소할 수 있다.

아래는 2번 입고의 상세항목 3번과 4번을 검수하는 요청 예시다. 한 주문의 현재 상세항목을 중복 없이 한 번씩 모두 보낸다. 상품 교체 전 ID가 포함되거나 추가된 품목이 누락되면 `400 VALIDATION_FAILED`로 거부된다. 상세를 다시 조회해 상품과 검수값을 확인한 후 재요청한다.

```json
{
  "inspectionLines": [
    {
      "inboundLineId": 3,
      "lots": [
        {
          "receivedQuantity": 100, "passQuantity": 0, "failQuantity": 100,
          "temperature": 15, "reason": null,
          "manufactureDate": "2026-12-10T09:00:00", "expirationDate": "2027-01-10T23:59:59"
        }
      ]
    },
    {
      "inboundLineId": 4,
      "lots": [
        {
          "receivedQuantity": 50, "passQuantity": 50, "failQuantity": 0,
          "temperature": -20, "reason": null,
          "manufactureDate": "2026-12-01T09:00:00", "expirationDate": "2027-06-01T23:59:59"
        }
      ]
    }
  ]
}
```

- 도착한 품목은 `inspectionLines[].lots`에 한 개 이상의 LOT를 보내고 `missingReason`은 비워 둔다. 같은 상세항목 내 제조일과 소비기한의 날짜 조합은 중복될 수 없다. LOT별 실입고 수량은 양수이며 0 이상인 합격 수량과 불합격 수량의 합과 같아야 한다. 제조일시와 소비기한은 필수다. 미래 제조일시, 제조일시보다 이른 소비기한은 거부한다. 소비기한이 지난 상품은 전량 불합격으로만 검수할 수 있다.
- 일부 품목이 전혀 도착하지 않았으면 해당 항목도 `{"inboundLineId": 4, "lots": [], "missingReason": "배송 누락"}`처럼 보낸다. 사유는 공백만 입력할 수 없고 최대 1,000자다. 모든 품목이 미도착이면 `400 VALIDATION_FAILED`로 거부한다. 이때 결과 저장 전까지 검수 시작을 취소할 수 있다.
- 검수 판정과 응답의 `inspections[]`에는 도착한 LOT만 포함한다. 한 품목이 미도착이어도 도착한 LOT가 모두 합격이면 주문은 `PASSED`다. 예정 수량보다 적게 도착한 품목은 실제 수량으로 LOT를 입력한다.
- `GET /api/inbound-orders/{id}`의 `lineDetailRes[]`에서 미도착 품목은 한 행으로 반환한다. `receivedQuantity`는 0이고 `missingReason`에는 앞뒤 공백을 제거한 사유가 들어간다. `inspectionId`, `lotId`, `lotReceivedQuantity`, `result`는 `null`이다. 격리와 적치 작업은 생성하지 않는다.
- 미도착 품목 자체를 요청에서 빼거나, 사유를 누락하거나, 도착 LOT에 미도착 사유를 함께 보내면 `400 VALIDATION_FAILED`로 거부한다. 주문은 `INSPECTING`을 유지하며 입력을 고쳐 재시도할 수 있다.
- 측정 온도(℃)는 정수부 최대 두 자리, 소수부 최대 두 자리다. 냉장(0~10℃ 포함)과 냉동(-18℃ 이하)은 입력이 필수이고, 상온은 선택이다. 범위를 벗어나면 합격 수량이 0이어야 한다.
- 사유는 최대 1,000자다. 전량 합격이면 `null`로 저장한다. 불합격 수량이 있으면 사유가 필요하다. 온도 이탈 또는 소비기한 만료로 전량 불합격하면 입력한 사유를 우선한다. 공백이거나 누락되면 `온도불량`, `소비기한 만료`, 두 조건 모두 해당하면 `소비기한 만료 , 온도불량`으로 기록한다.
- 응답의 `data`는 `inboundOrderId`, `status`, `inspections[]`로 구성된다. 각 검수 기록에는 상세항목 ID, 상품명, 검수 ID·검수자·검수 시각(`inspectedAt`), 수량, 판정, 온도, 제조일시, 소비기한, 사유가 포함된다.
- LOT별 `result`는 `PASSED`, `PARTIAL_PASS`, `FAILED`다. 주문의 `status`는 도착한 LOT가 전부 합격하면 `PASSED`, 전부 불합격하면 `FAILED`, 그 외에는 `PARTIAL_PASSED`다. 예시는 부분 합격 주문이다.

**일부 미도착 예시 (#174)** — 우유 7개가 도착하고 쌀 4개가 전부 누락된 경우다. `POST /api/inbound-orders/907/inspection` 호출 시 907번과 908번은 각각 우유와 쌀의 상세항목 ID다. 검수 저장 응답에는 우유의 검수 기록 한 건만 들어간다. [화면·API 검증 기록](../테스트/수동/A-입고-사용자.md#일부-품목-미도착-시연-순서-174)

```json
{
  "inspectionLines": [
    {"inboundLineId": 907, "lots": [{
      "receivedQuantity": 7, "passQuantity": 7, "failQuantity": 0,
      "temperature": 5, "manufactureDate": "2026-12-28T12:00:00",
      "expirationDate": "2027-01-08T12:00:00"
    }]},
    {"inboundLineId": 908, "lots": [], "missingReason": "배송 누락"}
  ]
}
```

저장 후 `GET /api/inbound-orders/907` 응답에서 미도착 행의 주요 필드는 다음과 같다.

```json
{
  "inboundLineId": 908, "expectedQuantity": 4, "receivedQuantity": 0,
  "missingReason": "배송 누락", "inspectionId": null, "lotId": null,
  "lotReceivedQuantity": null, "result": null
}
```

#### 입고 확정

`POST /api/inbound-orders/2/confirm`은 본문이 없다. 전체·부분 합격 주문에서 이미 생성된 LOT별 합격 수량만 확정한다. 아래는 2번 입고의 부분 합격 예시를 확정한 응답의 `data` 부분이다.

```json
{
  "inboundOrderId": 2,
  "status": "PUTAWAY_PENDING",
  "lots": [
    {
      "lotId": 3, "lotNumber": "LOT-20261201-4", "productId": 2, "productName": "냉동만두",
      "confirmQuantity": 50, "manufactureDate": "2026-12-01", "expirationDate": "2027-06-01"
    }
  ]
}
```

LOT 번호는 `LOT-제조일(yyyyMMdd)-검수ID` 형식이다. 상세항목 3번의 LOT는 전량 격리되어 확정 응답에 포함되지 않는다. 4번은 합격한 50개만 적치 대기 상태가 된다. 확정과 동시에 합격 수량이 양수인 LOT마다 [적치 작업](#적치)을 하나 생성한다. 각 위치에 실제로 적치한 수량만 가용 재고에 더한다.

| 오류 | 발생 조건 |
|---|---|
| `400 VALIDATION_FAILED` | 수량·날짜·온도·사유 오류, 검수 대상 누락·중복, 잘못된 페이징·정렬 |
| `401 UNAUTHORIZED` / `403 FORBIDDEN` | 인증 누락 또는 입고 변경 권한 부족 |
| `404 NOT_FOUND` | 대상이 없거나 다른 조직의 입고 요청·거래처·상품에 접근 |
| `409 INVALID_STATE` | 비활성·삭제 상품이나 거래처, 중복 검수, 검수 전·전량 불합격 후 확정, 중복 확정. `message`에서 구체적인 사유를 확인한다. |

#### 격리 재고 조회

검수 중 불합격 수량이 있으면 같은 트랜잭션에서 격리한다. 별도 `/reject` 호출은 없다. 아래 두 목록은 로그인 사용자의 조직 내에서만 조회할 수 있고 `page`, `size`, `sort`와 공통 페이지 응답을 사용한다.

`GET /api/inbound-orders/quality-holds?size=20&sort=remainingQuantity,desc`는 입고 출처(`INBOUND`)에서 격리 중(`HELD`)이고 잔량이 양수인 기록을 반환한다. 기본 정렬은 격리 시각, ID 내림차순이다. 다음은 부분 합격한 별도 주문의 `data.content[]` 예시다.

```json
{
  "qualityHoldId": 1, "orderId": 1, "lotNumber": "LOT-20260101-1",
  "reason": "파손", "productName": "우유", "supplierName": "거래처",
  "handledByStaffName": "검수자", "quantity": 30, "remainingQuantity": 30,
  "createdAt": "2026-12-18T16:22:40.219969"
}
```

#### 거래처 반송

입고 담당자 또는 조직 관리자가 `POST /api/inbound-orders/1/return-to-supplier`를 호출한다. 경로에는 격리 목록의 `orderId`를 넣는다. 아래 네 필드는 모두 필수다. `remainingQuantity`는 화면에서 마지막으로 조회한 **반송 전 잔량**이다. `returnQuantity`는 1 이상 잔량 이하의 정수이며 `reason`은 공백만으로 구성할 수 없고 최대 1,000자다.

```json
{"qualityHoldId": 1, "returnQuantity": 10, "remainingQuantity": 30, "reason": "납품처 회수"}
```

성공 시 `200`과 함께 아래 `data`를 반환한다. 응답의 `remainingQuantity`는 **반송 후 잔량**이다. 처리자는 로그인한 사용자로 기록한다. 잔량이 0이면 격리 목록에서 빠지고 반송 기록은 유지된다.

```json
{"returnToSupplierId": 1, "processedByStaffId": 2, "returnQuantity": 10, "remainingQuantity": 20}
```

| 오류 | 발생 조건 |
|---|---|
| `400 VALIDATION_FAILED` | 필드 누락, 공백 사유, 수량이 0 이하이거나 실제 잔량 초과 |
| `403 FORBIDDEN` | 반송 권한 없음 |
| `404 NOT_FOUND` | 해당 조직·입고 주문에 속하는 격리 기록 없음 |
| `409 CONFLICT` | 잠금 후 확인한 잔량과 요청 잔량 불일치. 목록과 반송 이력을 다시 확인하고 중복 전송 방지 |
| `409 INVALID_STATE` | 격리 중인 입고 불합격 건만 반송 가능 |

#### 반송 기록 조회

`GET /api/inbound-orders/return-to-supplier?page=0&size=10`은 확정 건마다 한 행을 반환한다. 기본 정렬은 처리 시각, ID 내림차순이다. 한 격리 건을 나눠 반송하면 동일한 `qualityHoldId`로 여러 기록이 남는다. `reason`은 반송 사유다. 다음은 `data.content[]` 예시다.

```json
{
  "returnToSupplierId": 1, "orderId": 1, "qualityHoldId": 1,
  "lotNumber": "LOT-20260101-1", "productName": "우유", "supplierName": "거래처",
  "reason": "납품처 회수", "processorName": "반송자", "returnQuantity": 10,
  "processedAt": "2026-12-18T16:23:00"
}
```

### 적치

입고·재고 담당자와 화면 개발자를 위한 #27 계약이다. 2026-12-22에 로컬 MySQL에서 [HTTP 요청과 결과](../테스트/수동/A-입고-사용자.md#적치-작업과-재고-반영-27)를 확인했다. 경로의 `{id}`는 적치 작업 번호 `taskId`다.

| Method | Path | 동작 |
|---|---|---|
| GET | `/api/putaway-tasks` | 조직별 목록·검색 |
| GET | `/api/putaway-tasks/{id}` | 작업 정보와 처리 이력 `lines`를 상세 ID 오름차순으로 반환 |
| POST | `/api/putaway-tasks/{id}/start` | 본문 없이 시작 또는 재개. `PENDING`·`ON_HOLD` → `IN_PROGRESS` |
| POST | `/api/putaway-tasks/{id}/complete` | 진행 중인 작업에서 한 위치에 부분 또는 전량 적치 |
| POST | `/api/putaway-tasks/{id}/hold` | 진행 중인 작업을 `ON_HOLD`로 변경. 본문은 `{"holdReason":"냉장 공간 확인"}`. 사유는 공백만 허용하지 않으며 최대 1,000자 |

세 POST의 성공 응답은 `200`이고 `data`는 `null`이다. 시작·재개 시 요청자가 담당자가 된다. 재개해도 최초 시작 시각과 마지막 보류 정보가 유지된다. 적치 처리자는 해당 완료 요청을 보낸 사용자다.

**목록 조회** — `GET /api/putaway-tasks?orderId=3&productId=1&status=PENDING&size=1`

`orderId`(입고 번호), `productId`, `status`는 모두 선택 조건이다. 기본값은 `page=0`, `size=20`, `sort=id,desc`다. 아래 예시는 확정 직후의 `data`다.

```json
{
  "content": [{
    "taskId": 3, "inboundOrderId": 3, "productId": 1, "productName": "Milk",
    "lotNumber": "LOT-20261222-6", "storageType": "CHILLED",
    "plannedQuantity": 30, "completedQuantity": 0, "remainingQuantity": 30,
    "assigneeName": null, "status": "PENDING", "createdAt": "2026-12-22T17:52:47.750242"
  }],
  "page": 0, "size": 1, "totalElements": 2, "totalPages": 2
}
```

**부분 적치** — `POST /api/putaway-tasks/2/complete`

```json
{"storageLocationId":1,"quantity":20,"remainingQuantity":50}
```

세 값 모두 필수다. 위치 ID와 이번 수량은 양수다. `remainingQuantity`에는 **처리 전 마지막으로 조회한 잔량**을 보낸다. 위 요청이 성공하면 20개가 즉시 가용 재고가 되고 잔량은 30개다. 다음 요청에는 30을 보낸다. 작업 잔량이 0이면 `COMPLETED`가 되고 같은 입고의 모든 작업이 완료되면 입고 주문도 `COMPLETED`가 된다.

**상세 조회** — `GET /api/putaway-tasks/2`의 부분 적치 직후 `data` 예시

```json
{
  "taskId": 2, "inboundOrderId": 3, "productId": 1, "productName": "Milk",
  "lotId": 4, "lotNumber": "LOT-20261220-4", "manufacturedDate": "2026-12-20",
  "expirationDate": "2027-01-30", "storageType": "CHILLED",
  "plannedQuantity": 50, "completedQuantity": 20, "remainingQuantity": 30,
  "status": "IN_PROGRESS", "assigneeName": "in27",
  "holdReason": null, "heldStaffName": null, "heldAt": null,
  "createdAt": "2026-12-22T17:52:47.747733", "startedAt": "2026-12-22T17:52:57.038143",
  "completedAt": null,
  "lines": [{
    "lineId": 4, "storageLocationId": 1, "warehouseName": "Depot", "locationCode": "C1",
    "quantity": 20, "remainingQuantity": 30, "processorName": "stock27",
    "createdAt": "2026-12-22T17:53:06.744993"
  }]
}
```

`lines[].remainingQuantity`는 해당 처리 **직후**의 잔량이다. 적치 전에는 `lines`가 빈 배열이다. 실패하면 작업·위치 사용량·상세·재고·거래 이력이 모두 롤백된다.

| 응답 | 발생 조건 |
|---|---|
| `400 VALIDATION_FAILED` | 필수 값 누락, 수량 0 이하, 음수 잔량, 빈 보류 사유, 허용하지 않은 정렬 필드 |
| `400 INVALID_REQUEST` | 조회한 잔량과 현재 잔량 불일치, 잔량 초과, 보관 유형 불일치. 잔량이 달라졌다면 상세를 다시 조회한다. |
| `403 FORBIDDEN` / `403 SUBSCRIPTION_REQUIRED` | 변경 권한 부족 / 업무 변경을 허용하는 구독 없음 |
| `404 NOT_FOUND` | 작업 또는 위치가 없거나 다른 조직에 속함 |
| `409 INVALID_STATE` | 중복 시작, 시작 전·보류 중·완료 후 적치, 위치 용량 초과 또는 비활성 창고·위치 |

### 재고·실사

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/inventory` | 상품·LOT·위치별 재고 조회(`status=QUARANTINED` 격리, `status=EXPIRED` 만료) |
| GET | `/api/dashboard/stock-summary` | 메인 화면·대시보드용 조직 전체 재고 합계 |
| GET | `/api/inventory/locations/{locationId}` | 특정 위치의 LOT별 재고 조회(#29) |
| GET | `/api/inventory/expiring` | 유통기한 임박 재고 조회(상품의 `imminentDays` 기준, #5) |
| GET | `/api/inventory/lots/{lotNumber}` | LOT 상세 재고 조회 |
| GET | `/api/inventory/movements` | 재고 이동 이력 조회 |
| POST | `/api/inventory/movements` | 위치 이동 요청 |
| POST | `/api/inventory/movements/{id}/start` | 이동 시작 |
| POST | `/api/inventory/movements/{id}/complete` | 위치 이동 완료 |
| POST | `/api/inventory/movements/{id}/cancel` | 위치 이동 취소 |
| POST | `/api/stocktakes` | 창고별 실사 생성 |
| GET | `/api/stocktakes` | 조직별 실사 목록 조회 |
| GET | `/api/stocktakes/{id}` | 실사 상세 및 LOT·위치별 조사 결과 조회 |
| POST | `/api/stocktakes/{id}/complete` | 실사 완료 및 차이 계산 |
| POST | `/api/stocktakes/{id}/cancel` | 조정 승인 전 실사 취소 |
| POST | `/api/inventory/adjustments` | 실사 상세별 재고 조정 승인 및 반영 |
| GET | `/api/inventory/transactions` | 재고 거래 이력 조회 |

#### 재고 합계 (`GET /api/dashboard/stock-summary`)

```json
{ "total": 17, "available": 7, "allocated": 3, "quarantined": 2, "expired": 5, "expiredRows": 1 }
```

- 로그인한 사용자는 역할과 관계없이 자기 조직의 합계를 조회한다. 재고가 없으면 모두 0이다.
- 유통기한이 오늘(서울 시간)보다 이른 LOT는 `available`·`allocated`·`quarantined`에 넣지 않고 `expired`로 센다. `expiredRows`는 만료 수량이 남은 재고 행 수다.

#### 재고 조회 기준 (#5)

- 로그인한 사용자는 자기 조직의 재고를 조회한다. 상품과 창고가 모두 로그인 조직에 속해야 하고, 거래 이력은 처리자도 같은 조직이어야 한다. 목록과 전체 건수에 같은 조건을 적용한다.
- 재고·임박·거래 이력 목록은 공통 페이징 응답을 사용한다. `page`는 0부터 시작하며 기본값은 0이다. 음수이면 `400 VALIDATION_FAILED`다. 세 목록 모두 `size`는 1~100(기본 20)이며 `sort`는 받지 않는다. 범위를 벗어난 `size`나 `sort`를 보내면 `400 VALIDATION_FAILED`다. LOT 상세는 페이징하지 않는다.
- 날짜는 서울 시간(`Asia/Seoul`) 기준이다. 임박·만료 조회는 가용·할당·격리 중 하나라도 수량이 양수인 위치만 포함한다.

| 요청 예시 | 조회 조건 | 정렬 |
|---|---|---|
| `GET /api/inventory?page=0` | 상태 필터 없이 조회한다. 수량이 모두 0인 행도 포함한다. | 재고 ID 오름차순 |
| `GET /api/inventory?status=QUARANTINED` | 격리 수량이 0보다 큰 행을 조회한다. 만료된 격리 재고도 포함한다. | 재고 ID 오름차순 |
| `GET /api/inventory?status=EXPIRED` | 유통기한이 오늘보다 이른 재고를 조회한다. 오늘 만료되는 재고는 제외한다. | 재고 ID 오름차순 |
| `GET /api/inventory/expiring?page=0` | 오늘부터 오늘 + 상품별 `imminentDays`까지 양쪽 경계일을 포함한다. | 유통기한, 재고 ID 오름차순 |
| `GET /api/inventory/lots/LOT-001` | LOT 전체 수량과 위치별 수량을 함께 반환한다. | 창고 코드, 위치 코드 오름차순 |
| `GET /api/inventory/transactions?page=0` | 재고 변경 한 건당 이력 한 행을 반환한다. | 처리 시각, 거래 ID 내림차순 |

재고·임박 목록의 `data.content[]` 예시

```json
{
  "id": 21, "sku": "YOGURT-001", "productName": "플레인 요거트",
  "lotNumber": "LOT-001", "expirationDate": "2026-12-23",
  "warehouseName": "서울 물류센터", "locationCode": "A-01",
  "availableQuantity": 30, "allocatedQuantity": 0, "quarantinedQuantity": 0, "totalQuantity": 30
}
```

- `id`는 LOT·위치별 재고 ID다. `totalQuantity`는 가용·할당·격리 수량의 합이다. `availableQuantity`는 저장된 가용 수량이며, 출고 허용 잔여 일수를 적용한 출고 가능 수량은 #6에서 판정한다.
- LOT 번호는 상품 안에서만 유일하다. 로그인 조직에서 일치하는 LOT가 없으면 `404 NOT_FOUND`, 여러 상품에 같은 LOT 번호가 있으면 `409 CONFLICT`다. LOT는 있지만 아직 적치하지 않았다면 `200`과 빈 `locations`, 수량 합계 0을 반환한다.

LOT 상세의 `data` 예시

```json
{
  "lotId": 7, "lotNumber": "LOT-001", "sku": "YOGURT-001", "productName": "플레인 요거트",
  "manufacturedDate": "2026-12-10", "expirationDate": "2026-12-23",
  "availableQuantity": 50, "allocatedQuantity": 0, "quarantinedQuantity": 0, "totalQuantity": 50,
  "locations": [
    {
      "inventoryBalanceId": 21, "warehouseName": "서울 물류센터", "locationCode": "A-01",
      "availableQuantity": 30, "allocatedQuantity": 0, "quarantinedQuantity": 0, "totalQuantity": 30
    },
    {
      "inventoryBalanceId": 22, "warehouseName": "서울 물류센터", "locationCode": "A-02",
      "availableQuantity": 20, "allocatedQuantity": 0, "quarantinedQuantity": 0, "totalQuantity": 20
    }
  ]
}
```

거래 이력의 `data.content[]` 예시

```json
{
  "id": 81, "inventoryBalanceId": 21, "sku": "YOGURT-001", "productName": "플레인 요거트",
  "lotNumber": "LOT-001", "warehouseName": "서울 물류센터", "locationCode": "A-01",
  "type": "PUTAWAY", "availableDelta": 30, "allocatedDelta": 0, "quarantinedDelta": 0,
  "referenceType": "PUTAWAY_LINE", "referenceId": 101,
  "createdById": 3, "createdByName": "김관리", "createdAt": "2026-12-18T09:30:00"
}
```

세 `Delta` 필드는 해당 거래의 상태별 증감량이다. 위 예시는 적치 상세 101번으로 가용 수량이 30개 증가한 거래다. 적치 완료 요청마다 내부 재고 서비스가 `referenceType=PUTAWAY_LINE`, `referenceId=lineId`로 거래를 기록한다. 별도 등록 API는 없다.

#### 보관 위치별 재고와 이동 이력 (#29)

로그인한 사용자는 자기 조직의 데이터만 조회한다. 아래 검색 조건은 선택 사항이며 응답 목록은 `data.content[]`에 담는다. 날짜는 `yyyy-MM-dd`로 입력한다. 시작일과 종료일을 모두 포함하며 시작일이 더 늦으면 `400 INVALID_REQUEST`다.

| 요청 예시 | 검색 조건 및 응답 |
|---|---|
| `GET /api/storage-locations?warehouseId=1&storageType=CHILLED&status=ACTIVE` | 창고·보관 유형·위치 상태로 검색한다. 공통 `page`, `size`, `sort`를 지원한다. 삭제된 창고·위치는 제외하고 `status=DELETED`는 400이다. |
| `GET /api/inventory/locations/5?productId=3&lotNumber=LOT-001&expirationFrom=2026-12-24&expirationTo=2027-01-31&storageType=CHILLED` | 위치 내 LOT를 상품 ID·LOT 번호·유통기한·상품 보관 유형으로 검색한다. 유통기한과 재고 ID 오름차순이다. |
| `GET /api/inventory/movements?requestedFrom=2026-12-24&requestedTo=2026-12-24&productId=3&lotNumber=LOT-001&status=COMPLETED&userId=2` | 요청일·상품 ID·LOT 번호·상태·처리자로 검색한다. 요청·시작·완료·취소 중 한 단계라도 해당 사용자가 처리한 건을 반환한다. 요청 시각과 이동 ID 내림차순이다. |

- 위치 검색은 `id`, `warehouseId`, `warehouseCode`, `warehouseName`, `code`, `storageType`, `capacity`, `usedCapacity`, `remainingCapacity`, `status`를 반환한다. 잔여 용량은 최대 용량에서 사용량을 뺀 값이다.
- 위치별 LOT와 이동 이력은 `page` 기본값 0, `size`는 1~100(기본 20)이다. 음수 페이지와 범위를 벗어난 `size`, `sort` 지정은 `400 VALIDATION_FAILED`다. LOT 번호는 앞뒤 공백을 제거하고 빈 값이면 필터를 적용하지 않는다.
- 위치별 LOT는 `inventoryBalanceId`, `inventoryLotId`, 상품 ID·SKU·상품명, LOT 번호·유통기한·보관 유형, 창고 ID·이름, 위치 ID·코드, 가용·할당·격리 수량과 합계를 제공한다. 세 수량이 모두 0인 행은 제외한다. 만료·격리 재고도 조회할 수 있다. 재고가 없는 위치는 200과 빈 목록, 존재하지 않거나 삭제된 위치·창고 또는 다른 조직의 위치는 404다.
- 이동 이력은 이동 ID, LOT·상품, 창고, 출발·도착 위치 ID와 코드, 이동 수량·사유·상태·취소 사유, 단계별 처리자 ID·이름과 시각을 제공한다. 아직 처리하지 않은 단계의 값은 null이다.

**이동 요청** `POST /api/inventory/movements`

```json
{
  "inventoryLotId": 15,
  "fromLocationId": 5,
  "toLocationId": 8,
  "quantity": 30,
  "reason": "보관 위치 재배치"
}
```

요청 필드는 모두 필수다. ID와 수량은 양수이며 사유는 공백만 입력할 수 없고 최대 255자다. 같은 조직의 활성 창고 안에서 서로 다른 활성 위치를 지정한다. 두 위치의 보관 유형이 상품과 일치해야 한다. 서울 기준 오늘보다 유통기한이 이른 LOT는 이동할 수 없다.

**등록 성공** `201 Created` 응답의 `data` 예시

```json
{
  "id": 17, "inventoryLotId": 15, "fromLocationId": 5, "toLocationId": 8,
  "quantity": 30, "reason": "보관 위치 재배치", "status": "REQUESTED",
  "requestedById": 2, "requestedAt": "2026-12-24T10:00:00"
}
```

**상태 변경** 아래 POST는 요청 본문 없이 호출한다. 정상 처리하면 200과 변경 결과를 반환한다.

| 경로 | 허용 상태 | 처리 결과 |
|---|---|---|
| `/api/inventory/movements/{id}/start` | `REQUESTED` | 이동 조건을 다시 확인하고 `IN_PROGRESS`로 변경한다. |
| `/api/inventory/movements/{id}/complete` | `IN_PROGRESS` | 위치와 재고를 잠그고 재검증한다. 이동 성공 시 `COMPLETED`로 변경한다. |
| `/api/inventory/movements/{id}/cancel` | `REQUESTED`, `IN_PROGRESS` | 수량 변경 없이 `CANCELLED`와 `MANUAL_CANCEL`을 기록한다. |

**완료 성공** `200 OK` 응답의 `data` 예시

```json
{
  "id": 17, "inventoryLotId": 15, "fromLocationId": 5, "toLocationId": 8,
  "quantity": 30, "status": "COMPLETED", "cancelReason": null,
  "startedById": 2, "completedById": 2, "cancelledById": null,
  "startedAt": "2026-12-24T10:05:00", "completedAt": "2026-12-24T10:15:00",
  "cancelledAt": null
}
```

- 요청과 시작 시 가용 재고와 잔여 공간을 확인하지만 예약하지 않는다. 완료 시 가용 수량과 위치 사용량을 출발지에서 빼고 도착지에 더한다. 할당·격리 수량은 그대로 유지한다.
- 동일한 이동 ID로 `MOVE_OUT`과 `MOVE_IN`을 한 건씩 기록한다. 수량·사용량·거래 이력·완료 상태를 한 트랜잭션에서 반영한다. 요청·시작·완료·취소는 감사 로그에 기록한다.
- 완료 직전의 부족으로 자동 취소되면 재고와 사용량은 바뀌지 않는다. 취소 상태와 사유를 저장한 뒤 409를 반환한다. 클라이언트는 이동 이력을 다시 조회해 최종 상태를 확인한다.

| 완료 요청 실패 조건 | HTTP 및 오류 코드 | 이동 결과 |
|---|---|---|
| 출발지 가용 재고 부족 | `409 INSUFFICIENT_STOCK` | `CANCELLED`, 사유 `INSUFFICIENT_STOCK` |
| 도착지 잔여 용량 부족 | `409 INVALID_STATE` | `CANCELLED`, 사유 `INSUFFICIENT_CAPACITY` |
| 시작 전 또는 이미 완료·취소된 작업 | `409 INVALID_STATE` | 기존 상태 유지 |
| 존재하지 않거나 타 조직의 이동 작업 | `404 NOT_FOUND` | 변경 없음 |

#### 재고 실사·조정 (#7)

**실사 등록** `POST /api/stocktakes` 요청 예시

```json
{
  "warehouseId": 3,
  "inventoryBalanceIds": [21]
}
```

- 로그인 조직의 활성 창고와 해당 창고의 재고를 선택한다. `inventoryBalanceIds`는 재고 조회의 `id` 목록이며, 한 건 이상 중복 없이 입력한다. 대상 중 하나라도 조회할 수 없으면 전체 등록을 취소한다.
- 등록 시점의 가용·할당·격리 수량 합계와 재고 버전을 상세별로 기록한다. 합계가 2,147,483,647을 넘으면 `409 INVALID_STATE`다.

등록 응답(`201`)의 `data` 예시

```json
{
  "id": 8, "warehouseId": 3, "warehouseName": "서울 물류센터",
  "status": "IN_PROGRESS", "startedAt": "2026-12-22T09:00:00"
}
```

**실사 조회**

| 요청 | 응답(`200`) |
|---|---|
| `GET /api/stocktakes?page=0` | 로그인 조직의 실사를 ID 내림차순으로 조회한다. 페이지는 0부터 시작하며 기본값은 0, `size`는 1~100(기본 20)이다. `data.content[]`는 등록 응답 필드에 `completedAt`을 추가한다. |
| `GET /api/stocktakes/8` | 목록 한 건에 `lines`를 추가한다. 실사 상세 ID 오름차순이며, 실측 전에는 `completedAt`, `countedQuantity`, `remainingQuantity`가 `null`이다. |

**실사 완료** `POST /api/stocktakes/8/complete` 요청 예시

```json
{
  "lines": [
    { "stocktakeLineId": 31, "countedQuantity": 25 }
  ]
}
```

- 상세 조회에서 받은 `stocktakeLineId`별로 실측 수량을 한 번씩 모두 입력한다. 0은 실물이 없다는 뜻이다. 누락·중복·음수·다른 실사의 상세 ID는 `400 INVALID_REQUEST`다.
- 완료 시 실측 수량과 완료 시각을 저장한다. 실제 재고와 위치 사용량은 조정 승인 시 변경한다. 차이가 없는 실사는 `COMPLETED`를 유지한다.

완료 응답(`200`) 및 완료 직후 상세 조회의 `data` 예시

```json
{
  "id": 8, "warehouseId": 3, "warehouseName": "서울 물류센터",
  "status": "COMPLETED", "startedAt": "2026-12-22T09:00:00", "completedAt": "2026-12-22T09:30:00",
  "lines": [
    {
      "stocktakeLineId": 31, "inventoryBalanceId": 21, "productId": 5,
      "sku": "YOGURT-001", "productName": "플레인 요거트", "inventoryLotId": 7,
      "lotNumber": "LOT-001", "expirationDate": "2026-12-23", "storageLocationId": 9,
      "locationCode": "A-01", "systemQuantity": 30, "countedQuantity": 25,
      "adjustedQuantity": 0, "remainingQuantity": -5
    }
  ]
}
```

**실사 마감** `POST /api/stocktakes/9/close`

- 요청 본문 없이 호출한다. `ORG_ADMIN`만 마감할 수 있다.
- `COMPLETED` 상태이고 조정 승인 이력이 한 건 이상이어야 한다. 남은 차이는 조정하지 않는다.
- 마감하면 `CLOSED`로 변경하고 감사 로그를 남긴다. 재고 수량은 바뀌지 않는다. 조건에 맞지 않으면 `409 INVALID_STATE`다.

**실사 취소** `POST /api/stocktakes/9/cancel` (#161)

- 요청 본문 없이 호출한다. 로그인 조직의 `INVENTORY_STAFF`와 `ORG_ADMIN`만 취소할 수 있다.
- `IN_PROGRESS` 또는 `COMPLETED` 상태에서 조정 승인 이력이 한 건도 없어야 한다. 실사 등록 후 재고 버전이 바뀌어도 취소할 수 있다.
- 취소하면 `CANCELLED`로 변경하고 감사 로그를 남긴다. 실측값과 기존 완료 시각은 유지한다. 재고 수량·위치 사용량은 바뀌지 않으며 재고 거래 이력도 생성하지 않는다.
- 부분 승인 후 취소, `ADJUSTED` 상태의 취소, 중복 취소는 `409 INVALID_STATE`다. 취소한 실사는 완료하거나 조정 승인할 수 없다.

진행 중 취소한 응답(`200`)의 `data` 예시

```json
{
  "id": 9, "warehouseId": 3, "warehouseName": "서울 물류센터",
  "status": "CANCELLED", "startedAt": "2026-12-22T10:00:00", "completedAt": null
}
```

**재고 조정 승인** `POST /api/inventory/adjustments` 요청 예시

```json
{
  "stocktakeId": 8, "stocktakeLineId": 31, "quantityDelta": -3,
  "reasonType": "LOSS", "reason": "창고 내 분실 3개 확인",
  "requestId": "958a6152-89b1-4dec-a40a-44a24aadba23"
}
```

- 모든 필드가 필수다. 승인자는 JWT의 사용자로 기록한다. `reasonType`은 `DAMAGE`, `LOSS`, `COUNT_ERROR`, `RECEIVING_ERROR`, `SHIPPING_ERROR`, `OTHER` 중 하나다. `reason`은 공백만 입력할 수 없으며 최대 255자다.
- `requestId`는 클라이언트가 승인 요청마다 생성하는 UUID다. 같은 요청을 재전송할 때는 기존 값을 사용한다. 이미 반영된 요청은 `409`로 거절하며, 다음 부분 승인에는 새 UUID를 쓴다.
- `remainingQuantity = countedQuantity - systemQuantity - adjustedQuantity`다. 이번 조정량(`quantityDelta`)은 남은 차이와 같은 방향으로 입력한다. 양수는 증가, 음수는 차감이다. 가용 수량과 위치 사용량만 같은 양만큼 변경한다.

부분 승인 응답(`201`)의 `data` 예시

```json
{
  "id": 42, "stocktakeId": 8, "stocktakeLineId": 31, "inventoryBalanceId": 21,
  "quantityDelta": -3, "adjustedQuantity": -3, "remainingQuantity": -2,
  "reasonType": "LOSS", "reason": "창고 내 분실 3개 확인", "approverId": 3, "status": "COMPLETED"
}
```

위 실사에서 남은 2개를 추가 차감하면 누적 조정량은 -5, 남은 수량은 0이 된다. 승인 후 모든 상세의 차이가 해소되면 실사 상태가 `ADJUSTED`로 바뀐다.

| 상태 코드 | 주요 실패 조건 |
|---|---|
| 400 | 요청값 검증 실패, 음수 페이지, 조정량이 0이거나 남은 차이와 반대 방향 |
| 404 | 대상이 없거나 다른 조직 소속, 요청한 실사에 속하지 않는 조정 대상, 수량 증가 조정 시 삭제된 상품 |
| 409 | 실사 중복 완료, 승인 이후 취소, 중복 취소, 취소한 실사의 완료·조정, 완료 전 조정, 재고 버전 불일치, 중복 승인 요청, 남은 차이 초과, 가용 수량·위치 용량 부족, 조정 시 창고·위치가 비활성 또는 삭제 상태 |

### 출고·FEFO·피킹

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/outbound-orders` | 출고 요청 등록(출고처 `customerId` 필수, #8) |
| GET | `/api/outbound-orders?status=&priority=&dueFilter=&openOnly=&pickedOn=&from=&to=&page=&size=` | 출고 요청 목록. `openOnly=true`는 출고 완료·취소 요청을 빼고, `pickedOn`(날짜)은 그날 피킹을 완료한 요청만 남긴다. `priority`(`HIGH`·`NORMAL`·`LOW`)는 선택이고 생략하면 전체다. `dueFilter`(#8)는 `OVERDUE`(오늘 0시 이전), `TODAY`(오늘), `SOON`(내일부터 3일 안)이고 출고 완료·취소 요청은 빼며 `from`·`to`와 함께 쓰면 겹치는 구간만 남는다. 없는 값은 400 `INVALID_REQUEST`(#9). 정렬 값이 같은 요청은 최근 등록순(`id` 내림차순)이다 |
| GET | `/api/outbound-orders/{id}` | 출고 요청 상세 |
| PATCH | `/api/outbound-orders/{id}` | 출고 요청일·출고처·우선순위·상품 수량을 한 번에 변경(접수 상태만, #8) |
| POST | `/api/outbound-orders/{id}/copy` | 지난 출고 요청 복사(`201`, #8) |
| PATCH | `/api/outbound-orders/{id}/lines/{lineId}` | 출고 요청 상품 수량 수정(할당 전만) |
| PATCH | `/api/outbound-orders/{id}/priority` | 출고 우선순위 변경(#9). 본문 `{ "priority": "HIGH" }`. 할당·피킹 중에도 가능하고 취소·출고 완료는 409 `INVALID_STATE`. 값이 없으면 400 `VALIDATION_FAILED`, 없는 값이면 400 `INVALID_REQUEST` |
| POST | `/api/outbound-orders/{id}/cancel` | 출고 요청 취소(할당 전만). 본문 `{ "reason", "memo" }`는 선택이고 사유를 기록한다(#8) |
| GET | `/api/outbound-orders/{id}/stock-check` | 출고 요청 상품별 출고 가능 재고 확인(조회 전용) |
| GET | `/api/outbound-orders/{id}/history` | 출고 요청 진행 이력(조회 전용, #8). 요청의 감사 로그를 시각순 배열로 준다. 피킹 기록도 출고 요청 대상으로 남아 할당 해제로 피킹 작업이 삭제돼도 보인다. 이 방식 전에 남은 피킹 기록은 작업이 남아 있을 때만 보인다. 항목은 `id`, `action`, `actorId`, `actorName`, `summary`, `createdAt`. 없는 요청·다른 조직은 `404 NOT_FOUND`. 이력은 감사 로그가 남는 단계(등록, 수량·요청일 변경, 할당·해제, 피킹 시작·완료·담당자 변경·보류 해제, 검수, 확정, 취소)만 나온다 |
| POST | `/api/outbound-orders/{id}/allocate` | FEFO 재고 할당. 유통기한이 빠른 순, 같으면 먼저 입고된 LOT(LOT id), 같으면 보관 위치 코드 순으로 가져간다 |
| GET | `/api/outbound-orders/{id}/allocations` | LOT 할당 결과 조회. 항목은 `id`, `outboundLineId`, `inventoryBalanceId`, `inventoryLotId`, `lotNumber`, `quantity`, `status`, `expirationDate`, `fefoRank`, `remainingDays`. 할당·해제 응답의 `allocations`도 같다 |
| GET | `/api/outbound-orders/{id}/allocation-preview` | 할당 미리 보기(저장 없는 계산값, #6) |
| GET | `/api/outbound-orders/partial-allocations?minutes=1440` | 재고 일부만 잡은 채 기다리는 출고 요청(#6). `WAITING_STOCK`이면서 첫 할당 뒤 `minutes`분(기본 1440, 1 이상)이 넘은 요청을 오래된 순으로 준다. 응답 `[{ outboundOrderId, customerName, requestedDate, allocatedQuantity, allocatedAt, elapsedMinutes }]`. 48시간이 넘으면 서버가 10분마다 찾아 자동으로 해제하고, 전부 할당할 수 있는 요청만 다시 할당한다. 기준이 1 미만이면 400 `VALIDATION_FAILED` |
| POST | `/api/outbound-orders/allocate-batch` | 여러 출고 요청 일괄 할당(#6). 출고 날짜(`requestedDate`의 날짜)가 빠른 순, 같으면 우선순위가 높은 순, 같으면 출고일시가 빠른 순, 같으면 등록순으로 처리한다 |
| POST | `/api/outbound-orders/{id}/release` | 할당 해제(해제 후 재할당, #6) |
| GET | `/api/outbound-orders/lot-trace?lotId=` | LOT별 출고처 추적(출고 확정 건만, #8) |
| GET | `/api/outbound-orders/lot-trace/lots?keyword=` | 추적할 LOT 후보 검색(#8). LOT 번호에 `keyword`가 들어간 같은 조직 LOT를 대소문자 구분 없이 최대 20건 준다. 출고된 적 있는 LOT가 먼저이고 그 안에서는 최근 등록순이다. `keyword`가 비면 전체에서 고른다. 응답 `[{ lotId, lotNumber, productName, shippedCount }]` |
| GET | `/api/outbound-orders/summary` | 출고 현황 요약(#8, #9). `statusCounts`(상태별 건수), `todayScheduled`(오늘 출고 예정), `urgentPending`(우선순위 `HIGH`이고 출고 완료·취소가 아닌 요청 수, 출고일 무관), `todayPickingCompleted`(오늘 완료한 피킹 작업 수), `overdue`(납기 초과 진행 중 요청 수, #8) |
| POST | `/api/lot-recalls` | LOT 리콜 등록(`ORG_ADMIN`, `201`, #8) |
| POST | `/api/lot-recalls/{id}/release` | LOT 리콜 해제(`ORG_ADMIN`, `200`, #8) |
| GET | `/api/lot-recalls` | 리콜 중인 LOT 목록(#8) |
| POST | `/api/customers` | 출고처 등록(#8) |
| GET | `/api/customers` | 출고처 검색·목록(#8). 정렬 값이 같으면 등록순(`id` 오름차순)이다 |
| PATCH | `/api/customers/{id}` | 출고처 이름·주소 수정(#8) |
| POST | `/api/customers/{id}/deactivate` | 출고처 사용 중지(#8) |
| POST | `/api/customers/{id}/activate` | 출고처 다시 사용(#8) |
| GET | `/api/picking-tasks?status=&outboundOrderId=&priority=&page=&size=` | 피킹 작업 목록(#9). `priority`(`HIGH`·`NORMAL`·`LOW`, 선택)는 출고 요청의 우선순위로 거른다. 출고 날짜(`requestedDate`의 날짜) 빠른 순, 같으면 우선순위 높은 순(상→중→하), 같으면 출고일시 빠른 순, 같으면 출고 요청 등록순이고 `sort`는 순서에 영향이 없다. `byNumber=true`면 작업 번호순이며 피킹 화면의 기본값이다. 응답에는 출고 일시 `requestedDate`가 들어간다 |
| GET | `/api/picking-tasks/productivity?from=&to=` | 작업자별 피킹 생산성(#9). 완료일 기준 기간(`yyyy-MM-dd`, 선택, `to` 포함). 응답 `assigneeId`, `assigneeName`, `completedCount`, `averageSeconds`(시작→완료 평균 초), `shortRate`(부족 라인/전체 라인, 0.0~1.0). `from`이 `to`보다 늦으면 400 |
| GET | `/api/picking-tasks/productivity/daily?from=&to=&assigneeId=` | 생산성 일자별 추이(#9). `from`·`to`(`yyyy-MM-dd`)는 필수이고 둘 다 포함, 최대 92일. `assigneeId`는 선택(특정 작업자만). 응답 `[{ date, completedCount, averageSeconds, shortRate }]`를 날짜 오름차순으로 주며 작업이 없는 날은 0으로 채운다. 기간 누락·역전·92일 초과는 400 `VALIDATION_FAILED` |
| GET | `/api/picking-tasks/stalled?minutes=60` | 오래 방치된 진행 중 작업(#9). 시작한 지 `minutes`분(기본 60, 1 이상)이 넘은 `IN_PROGRESS` 작업을 오래된 순으로. 응답 `[{ taskId, outboundOrderId, assigneeId, assigneeName, startedAt, elapsedMinutes }]`. 담당자 재배정(`PATCH .../assignee`)과 이어 쓴다. 기준이 1 미만이면 400 `VALIDATION_FAILED` |
| GET | `/api/picking-tasks/slow?from=&to=&factor=2.0` | 평균보다 오래 걸려 완료한 작업(#9). 완료일 기준 기간(`yyyy-MM-dd`, 필수, 최대 92일)의 조직 전체 평균 소요 시간의 `factor`배(기본 2.0, 1.0 초과)를 넘긴 작업을 소요 시간이 긴 순으로. 응답 `[{ taskId, outboundOrderId, assigneeId, assigneeName, completedAt, durationSeconds, averageSeconds }]`. 기간 누락·역전·92일 초과·`factor` 1.0 이하는 400 `VALIDATION_FAILED` |
| GET | `/api/picking-tasks/short-reasons?from=&to=` | 부족 사유별 통계(#9). 완료된 작업의 부족 라인만 집계하고 기간은 완료일 기준(`yyyy-MM-dd`, 선택, `to` 포함). 응답 `[{ reason, lineCount, shortQuantity }]`, 건수 많은 순(같으면 사유순). 사유는 입력 그대로 묶는다. `from`이 `to`보다 늦으면 400 `VALIDATION_FAILED` |
| GET | `/api/picking-tasks/short-stocks` | 덜 담은 뒤 아직 실사하지 않은 재고(#9). 완료된 작업에서 할당보다 적게 담은 재고를 재고(LOT·위치)마다 한 줄로 합쳐 최근에 덜 담은 순으로 준다. 응답 `[{ inventoryBalanceId, productName, lotNumber, warehouseName, locationCode, availableQuantity, shortQuantity, reasons, lastPickedAt }]`. 피킹 완료 뒤에 시작한 실사가 `COMPLETED`·`ADJUSTED`이면 빠지고, 가용·할당 수량이 모두 0인 재고도 빠진다. 재고 수량은 바꾸지 않는다. 할당을 해제해 피킹 작업이 지워진 요청은 포함하지 않는다 |
| GET | `/api/shipping-inspections/fail-reasons?from=&to=` | 출고 검수 불합격 사유별 통계(#9). `FAILED` 검수만 집계하고 기간은 검수 시각 기준(`yyyy-MM-dd`, 선택, `to` 포함, 검수 시각이 없는 이전 이력은 기간을 주면 제외). 사유는 앞뒤 공백을 지워 합산한다. 응답 `[{ reason, count }]`, 건수 많은 순(같으면 사유 가나다순). `from`이 `to`보다 늦으면 400 `VALIDATION_FAILED`. 할당 해제로 생기는 시스템 불합격도 포함한다 |
| POST | `/api/picking-tasks/{id}/start` | 피킹 시작(`PENDING` → `IN_PROGRESS`, 시작한 사용자를 담당자로 기록, #9). 할당한 LOT 중 리콜 중인 것이 있으면 409 `INVALID_STATE`다. 묶음 시작도 같으며, 문구에 해당 작업 번호와 LOT 번호를 모두 담고 아무 작업도 시작하지 않는다 |
| POST | `/api/picking-tasks/{id}/complete` | 피킹 완료(`IN_PROGRESS`만, 라인별 `quantity`, 부족하면 `shortReason` 필수, #9). 담당자 또는 `ORG_ADMIN`만 가능하고 그 밖에는 403 `FORBIDDEN`이다. 수량이 1개 이상인 라인의 LOT가 리콜 중이면 409 `INVALID_STATE`이고 아무것도 저장하지 않으며, 그 라인을 수량 0과 사유로 보내면 완료된다. `ORG_ADMIN`이 대신 완료하면 감사 로그 요약에 담당자를 남긴다 |
| GET | `/api/picking-tasks/assignees` | 담당자 후보 조회(#9). 같은 조직의 활성 사용자 중 `OUTBOUND_STAFF` 또는 `ORG_ADMIN`을 이름순으로 한 번씩. 응답 `[{ id, name }]` |
| PATCH | `/api/picking-tasks/{id}/assignee` | 피킹 담당자 변경(#9). 본문 `{ "assigneeId": 7 }`. `IN_PROGRESS`만 가능(아니면 409 `INVALID_STATE`), 시작 시각은 유지. 같은 조직의 활성 사용자만 가능하며 없거나 다른 조직·비활성이면 404 `NOT_FOUND_USER`, 현재 담당자와 같거나 `assigneeId` 누락이면 400 `VALIDATION_FAILED`. 새 담당자는 `OUTBOUND_STAFF` 또는 `ORG_ADMIN`이어야 하고 아니면 400 `VALIDATION_FAILED`. 감사 로그 `PICKING_REASSIGNED` |
| POST | `/api/picking-waves` | 피킹 작업 묶기(#9). 본문 `{ "taskIds": [1, 2] }`(2건 이상), `201`. 대기 중이고 다른 묶음에 없는 작업만 가능 |
| GET | `/api/picking-waves/{id}` | 묶음 조회. 응답 `{ id, status, assigneeId, tasks, walkLines }` |
| POST | `/api/picking-waves/{id}/start` | 묶음의 작업을 모두 시작 |
| POST | `/api/picking-waves/{id}/complete` | 묶음의 작업을 모두 완료. 본문 `{ "lines": [...] }`(작업 완료와 같은 라인 형식) |
| DELETE | `/api/picking-waves/{id}/tasks/{taskId}` | 대기 중인 묶음에서 작업 빼기. 1건만 남아 묶음이 해체되면 `data`가 `null` |
| POST | `/api/outbound-orders/{id}/inspection` | 출고 검수(`result`, 불합격이면 `reason` 필수, `201`, #9). 불합격에 `"hold": true`를 보내면 재피킹 대신 보류. 합격에 보내면 400 `VALIDATION_FAILED` |
| POST | `/api/picking-tasks/{id}/resume` | 보류 해제(`ON_HOLD` → `PENDING`, 본문 없음, #9). 보류가 아니면 409 `INVALID_STATE` |
| POST | `/api/outbound-orders/{id}/confirm` | 출고 확정 및 재고 차감(요청 본문 없음, `200`, #10) |
| GET | `/api/outbound-orders/{id}/shipment` | 출고 확정 결과 재조회(`200`, #10) |
| GET | `/api/outbound-orders/performance` | 기간별 출고 실적 집계(`from`, `to`, `groupBy`, #10) |
| GET | `/api/outbound-settings` | 당일 출고 마감 시각 조회. 응답 `{ cutoffTime }`(`HH:mm:ss`). 설정한 적이 없는 조직은 기본값 `14:00:00` |
| PUT | `/api/outbound-settings/cutoff` | 당일 출고 마감 시각 변경(`ORG_ADMIN`). 본문 `{ "cutoffTime": "15:00" }`, 응답은 조회와 같다. 값이 없으면 400 `VALIDATION_FAILED`, 동시에 처음 저장하면 하나는 409 `INVALID_STATE`. 감사 로그 `OUTBOUND_CUTOFF_CHANGED` |

- 피킹 완료 요청: `{"lines":[{"pickingLineId":1,"quantity":8,"shortReason":"파손 2개"}]}`. `quantity`는 0 이상, 할당 수량 이하다. 할당 수량보다 적은데 `shortReason`이 없거나 범위를 벗어나면 `400 VALIDATION_FAILED`, 대기 중이 아닌 작업의 시작이나 진행 중이 아닌 작업의 완료는 `409 INVALID_STATE`다.

- 피킹 작업은 전부 할당(`ALLOCATED`)되면 자동으로 생긴다. 출고 요청은 피킹을 시작할 때 `PICKING`, 완료하면 `INSPECTING`이 된다. 시작 전에는 할당을 해제할 수 있고(작업도 삭제), 시작한 뒤에는 `409 INVALID_STATE`다. 예외로, 검수 중(`INSPECTING`)인 요청에 출고 기준에 미달하거나 리콜 중인 LOT가 있으면 해제할 수 있다. 검수 불합격으로 다시 피킹하기 전(작업이 `PENDING`·`ON_HOLD`)에도 리콜 중인 LOT가 있으면 해제할 수 있다.
- 검수가 `FAILED`면 작업이 `PENDING`, 할당이 `ALLOCATED`, 출고 요청이 `PICKING`으로 돌아가 다시 피킹한다. 합격한 요청을 다시 합격으로 보내면 `409 INVALID_STATE`다. 합격을 잘못 기록했다면 출고 확정 전까지 `FAILED`를 보내 불합격으로 정정할 수 있고, 처리는 일반 불합격과 같다(`hold`도 쓸 수 있다). 정정 이력은 새 검수 기록과 감사 로그 `OUTBOUND_INSPECTED`로 남는다.
- `hold: true`인 불합격은 작업이 `ON_HOLD`가 된다. 라인 입력값과 담당자는 비우고, 할당은 `ALLOCATED`, 출고 요청은 `PICKING`이다. 보류를 풀기 전에는 시작이 409이고, 할당 해제도 리콜 중인 LOT가 없으면 409다.
- 피킹 시작·완료·담당자 변경·보류 해제와 출고 검수는 감사 로그(`PICKING_STARTED`, `PICKING_COMPLETED`, `PICKING_REASSIGNED`, `PICKING_RESUMED`, `OUTBOUND_INSPECTED`)를 남긴다. 대상은 모두 출고 요청이다.
- 피킹 응답의 상태 필드는 작업이 `pickingStatus`, 출고 요청이 `outboundStatus`다.
- 피킹 작업 응답에는 소속 묶음 ID `waveId`가 있다(묶음이 없으면 `null`, #9).
- 묶음 응답의 `walkLines`는 같은 재고(`inventoryBalanceId`)의 라인을 합쳐 창고, 위치, LOT 순으로 정렬한 `{ inventoryBalanceId, warehouseName, locationCode, productName, lotNumber, expirationDate, totalQuantity, pickSequence, items }`이고, `items`는 작업별 라인 `{ taskId, outboundOrderId, pickingLineId, allocatedQuantity, quantity, shortReason }`이다.
- 묶음에 속한 작업은 개별 시작·완료 API가 409 `INVALID_STATE`다. 시작·완료는 전부 성공하거나 전부 취소된다. 묶음에 없는 라인이 있거나 라인이 중복되면 400 `VALIDATION_FAILED`다. 검수는 출고 요청별로 한다.
- 할당 해제·재피킹된 작업은 묶음에서 빠지고, 1건 이하로 남으면 묶음을 지운다. 묶인 작업의 담당자를 바꾸면 묶음 전체의 담당자가 바뀐다.
- 출고 우선순위 `priority`는 `HIGH`(상, 화면에는 긴급으로 표시), `NORMAL`(중, 기본값), `LOW`(하)다. 출고 요청 등록 본문에 선택 값으로 보낼 수 있고, 출고 요청과 피킹 작업 응답에 포함된다(#9).
- 피킹 라인 응답에는 창고 이름 `warehouseName`(위치가 없으면 null), 상품명 `productName`, 보관 위치 코드 `locationCode`(없으면 null), LOT 번호 `lotNumber`(없으면 null), 유통기한 `expirationDate`(없으면 null)와 피킹 순서 `pickSequence`(1부터)가 있다. 위치 코드는 창고 안에서만 유일하므로 창고 이름과 함께 봐야 한다. 라인은 창고 이름, 위치 코드 오름차순, 위치 없는 라인은 맨 뒤로 정렬된다. 창고와 위치 코드가 같으면 LOT 유통기한이 빠른 순(FEFO), 그것도 같으면 라인 순이다(#9, #6).
- 시작·완료 시각을 기록하며, 재피킹하면 비운다. 시각이 없는 기존 작업은 생산성 집계에서 제외한다(#9).

출고 확정(`POST /api/outbound-orders/{id}/confirm`, #10) 응답 `data`:

```json
{
  "id": 1,
  "status": "SHIPPED",
  "shippedAt": "2026-12-11T15:00:00",
  "lines": [
    { "inventoryLotId": 1, "inventoryBalanceId": 1, "quantity": 8 }
  ]
}
```

- 요청이 `INSPECTING`이고 최신 검수가 `PASSED`일 때만 확정한다. `lines[].quantity`는 실출고(피킹) 수량이다. LOT 번호와 위치 코드는 재고(#5) 연동 후 추가한다.
- 실출고 수량 합계가 0이면 확정은 `409 INVALID_STATE`다. 이 요청은 `INSPECTING` 상태에서도 할당을 해제할 수 있고, 검수 합격이 있었다면 불합격 이력(`실출고 수량 없음으로 할당 해제`)을 남겨 무효가 된다.
- 확정 직전에 LOT를 다시 검사한다. 기준일은 오늘과 출고 요청일 중 늦은 날이고, 유통기한까지 남은 일수가 `minShippableDays`보다 적은 LOT가 하나라도 있으면 전체를 거부한다. 피킹 수량이 0인 LOT는 나가지 않으므로 판정하지 않는다. 이때는 할당을 해제하고 다시 할당해야 한다. 해제하면 피킹 작업이 삭제되고, 이전 검수 합격은 불합격 이력(`출고 기준 미달로 할당 해제`)을 남겨 무효가 되며, 요청은 `REQUESTED`로 돌아간다.
- 재고 확인과 할당의 판정 기준일도 오늘과 출고 요청일 중 늦은 날이다. 검수 사유와 피킹 부족 사유는 255자 이하이며 넘으면 `400`이다.
- 할당 수량 전체를 할당 재고에서 차감하고, 미출고 잔량은 가용으로 되돌린다. 거래 이력은 `SHIPMENT`(실출고)와 `RELEASE`(잔량)이고 실제 재고로 동작한다. 실출고 수량만큼 그 보관 위치의 사용 용량도 줄인다. 피킹 수량이 0이면 `RELEASE`만 남고, 같은 요청을 동시에 확정해도 한 번만 차감한다.
- 에러: 다른 담당 역할 `403 FORBIDDEN`, 없는 요청·다른 조직 `404 NOT_FOUND`, 검수 전·불합격·이미 확정·실출고 0개·출고 기준 미달 `409 INVALID_STATE`. 실패하면 상태·재고·이력이 함께 롤백된다.
- 감사 로그 `OUTBOUND_SHIPPED`를 남긴다.

출고 확정 결과 재조회(`GET /api/outbound-orders/{id}/shipment`, #10) 응답 `data`:

```json
{
  "id": 1,
  "status": "SHIPPED",
  "shippedAt": "2026-12-11T15:00:00",
  "confirmedById": 3,
  "confirmedByName": "김출고",
  "customerName": "행복마트",
  "customerAddress": "서울시 강남구 1",
  "lines": [
    { "inventoryLotId": 1, "inventoryBalanceId": 1, "lotNumber": "MILK-1220", "locationCode": "A-01",
      "allocatedQuantity": 10, "quantity": 8 }
  ]
}
```

- `lines`는 `inventoryBalanceId` 순이다. 실출고가 0인 라인도 포함한다.
- `customerName`과 `customerAddress`는 확정할 때의 출고처 정보다. 나중에 출고처를 고쳐도 바뀌지 않는다. 주소가 없던 출고처면 `null`이다.
- 확정자는 감사 로그 `OUTBOUND_SHIPPED`의 처리자다. 로그를 찾지 못하면 `confirmedById`와 `confirmedByName`은 `null`이다.
- 로그인한 사용자는 역할과 관계없이 자기 조직의 결과를 조회한다. 없는 요청·다른 조직은 `404 NOT_FOUND`, 확정하지 않은 요청은 `409 INVALID_STATE`다.

기간별 출고 실적(`GET /api/outbound-orders/performance?from=2026-12-01&to=2026-12-03&groupBy=DATE`, #10) 응답 `data`:

```json
[
  { "date": "2026-12-01", "customerId": null, "customerName": null, "orderCount": 2, "quantity": 35 },
  { "date": "2026-12-02", "customerId": null, "customerName": null, "orderCount": 0, "quantity": 0 },
  { "date": "2026-12-03", "customerId": null, "customerName": null, "orderCount": 1, "quantity": 8 }
]
```

- 출고 확정한 요청만 센다. 날짜는 확정 시각 기준이고 `quantity`는 실출고 수량 합계다.
- `from`, `to`(`yyyy-MM-dd`)는 필수이고 두 날짜를 포함한다. 기간은 최대 92일이다.
- `groupBy`는 `DATE`(기본값) 또는 `CUSTOMER`다. `DATE`는 출고가 없는 날도 0으로 돌려준다. `CUSTOMER`는 출고가 있는 출고처만 수량이 많은 순(같으면 출고처 ID 순)으로 돌려주며 `date`가 `null`이다.
- 로그인한 사용자는 역할과 관계없이 자기 조직의 실적을 조회한다. 기간 누락·역전·초과와 잘못된 `groupBy`는 `400`이다.

LOT 리콜 보류(`/api/lot-recalls`, #8):

- 등록 요청: `{"lotId": 3, "reason": "세균 검출"}`. `reason`은 필수이며 255자 이하다. 응답 `data`에는 등록한 리콜과 그 LOT가 이미 나간 출고처(LOT별 출고처 추적과 같은 기준)인 `shipments`, 아직 나가지 않았지만 그 LOT를 잡고 있는 출고 요청인 `pendingOrders`가 함께 온다.

```json
{
  "recall": { "id": 1, "lotId": 3, "lotNumber": "LOT-20261201-4", "reason": "세균 검출", "active": true, "createdAt": "2026-12-17T15:00:00" },
  "shipments": [
    { "outboundOrderId": 12, "customerId": 5, "customerName": "가나마트", "quantity": 20, "shippedAt": "2026-12-15T10:30:00" }
  ],
  "pendingOrders": [
    { "outboundOrderId": 14, "customerName": "가나마트", "status": "ALLOCATED", "requestedDate": "2026-12-19T09:00:00", "quantity": 10 }
  ]
}
```

- `pendingOrders`는 그 LOT의 할당이 `ALLOCATED`·`PICKED`인 출고 요청이다. 요청마다 한 건으로 수량을 합치고 출고일시가 빠른 순이며, 없으면 빈 배열이다.
- 해제 요청에는 본문이 없고 `data`는 `recall`과 같은 모양이다(`active`는 `false`). 해제해도 이력은 남으며 같은 LOT를 다시 등록할 수 있다.
- 목록은 자기 조직의 리콜 중인 건만 최신순 배열로 돌려준다. 로그인한 사용자가 역할과 관계없이 조회한다.
- 리콜 중인 LOT는 새 할당의 후보에서 빠진다. 다른 LOT로 채우지 못하면 `WAITING_STOCK`이 된다.
- 등록 전에 이미 할당된 요청은 자동으로 해제하지 않는다. 리콜 LOT를 잡고 있는 작업은 피킹을 시작할 수 없고, 피킹 중 리콜된 LOT는 수량을 1개 이상 넣어 완료할 수 없다(둘 다 `409 INVALID_STATE`). 리콜 LOT를 1개 이상 피킹한 요청은 출고 확정이 `409 INVALID_STATE`이고, 출고 기준 미달과 같은 방식으로 할당을 해제한 뒤 다시 할당한다. 검수 불합격으로 재피킹을 기다리거나 보류 중인 요청도 해제할 수 있다. 리콜을 해제하면 그대로 확정할 수 있다.
- 에러: 관리자가 아닌 등록·해제 `403 FORBIDDEN`, 없는 LOT·리콜과 다른 조직 `404 NOT_FOUND`, 이미 리콜 중인 LOT `409 DUPLICATE_REQUEST`, 이미 해제한 리콜 `409 INVALID_STATE`.
- 감사 로그 `LOT_RECALL_REGISTERED`, `LOT_RECALL_RELEASED`를 남긴다.
- `stock-check`와 출고 요청 등록 시의 가용 수량에도 리콜 LOT는 들어가지 않는다.

#### 창고 만료 재고 폐기 (#12)

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/inventory/disposal-requests` | 수동 폐기 요청 생성 |
| GET | `/api/inventory/disposal-requests` | 폐기 요청 목록 조회 |
| GET | `/api/inventory/disposal-requests/{id}` | 폐기 요청 상세 조회 |
| POST | `/api/inventory/disposal-requests/{id}/approve` | 폐기 승인 및 재고 격리 |
| POST | `/api/inventory/disposal-requests/{id}/reject` | 폐기 요청 반려 |
| POST | `/api/inventory/disposal-requests/{id}/process` | 부분·전량 폐기 처리 |

- 만료 LOT만 폐기 요청할 수 있다.
- 요청 출처는 `MANUAL`, `SCHEDULED`로 구분한다.
- 스케줄러는 만료 재고의 폐기 요청을 자동 생성한다.
- 승인 시 가용 수량을 격리 수량으로 이동한다.
- 폐기 처리 시 격리 수량과 보관 위치 사용 용량을 차감하고 거래 이력을 기록한다.
- 부분 폐기 시 `IN_PROGRESS`, 전량 폐기 시 `COMPLETED`로 전환한다.
- 상태값은 `PENDING_APPROVAL`, `APPROVED`, `REJECTED`, `IN_PROGRESS`, `COMPLETED`다.

##### 폐기 요청 생성

`POST /api/inventory/disposal-requests`

- 요청 헤더 `Idempotency-Key` 필수
- 요청 본문 예시
  `{"inventoryBalanceId": 1, "quantity": 5, "reason": "유통기한 만료"}`
- 성공 시 `201 Created`
- 같은 요청 키 또는 같은 재고의 진행 중인 폐기 요청은 중복 생성할 수 없다.

##### 폐기 요청 반려

`POST /api/inventory/disposal-requests/{id}/reject`

- 요청 본문 예시
  `{"reason": "폐기 대상 재확인 필요"}`
- 성공 시 `200 OK`

##### 폐기 처리

`POST /api/inventory/disposal-requests/{id}/process`

- 요청 본문 예시
  `{"quantity": 2}`
- 승인된 요청의 남은 수량 범위에서 처리한다.
- 성공 시 `200 OK`

##### 폐기 요청 응답

- 생성·상세·승인·반려·처리 응답은 `ApiResponse<InventoryDisposalRequestRes>`를 사용한다.
- 목록은 `ApiResponse<PageResponse<InventoryDisposalRequestRes>>`를 사용한다.
- 응답 필드는 다음과 같다.
  - `id`, `inventoryBalanceId`, `inventoryLotId`
  - `productName`, `lotNumber`, `expirationDate`, `warehouseName`, `locationCode`
  - `source`, `status`
  - `requestedQuantity`, `disposedQuantity`, `reason`
  - `requestedById`, `requestedByName`
  - `decidedById`, `decidedByName`, `rejectionReason`
  - `requestedAt`, `decidedAt`, `completedAt`
- 목록은 `status`로 필터링할 수 있다.

### 반품·품질

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/returns` | 반품 접수 |
| GET | `/api/returns` | 반품 목록 |
| GET | `/api/returns/{id}` | 반품 상세 |
| POST | `/api/returns/{id}/inspection` | 반품 검수 |
| POST | `/api/returns/{id}/restock` | 재판매 가능 상품 재입고 |
| POST | `/api/returns/{id}/quarantine` | 품질 보류·격리 |
| POST | `/api/returns/{id}/dispose` | 폐기 처리 |


반품 처리 요청과 응답:

- 공통 성공 응답은 `ApiResponse<ReturnOrderRes>`이며 HTTP `200`이다. `data`에는 `id`, `outboundOrderId`, `status`, `reason`, `lines`, `inspection`이 포함된다.
- 재입고 요청 `POST /api/returns/{id}/restock`:
  `{"inventoryLotId": 1, "storageLocationId": 2, "quantity": 3}`
- 격리 요청 `POST /api/returns/{id}/quarantine`:
  `{"inventoryLotId": 1, "storageLocationId": 2, "quantity": 3, "reason": "품질 확인 필요"}`
- 폐기 요청 `POST /api/returns/{id}/dispose`:
  `{"quantity": 3, "reason": "폐기 대상"}`
- 재입고·격리는 `QUALITY_STAFF`, `ORG_ADMIN`이 가능하고 폐기는 `ORG_ADMIN`만 가능하다.
- 격리분 폐기 `POST /api/returns/{id}/dispose-quarantine`은 `ORG_ADMIN`만 가능하다. 요청 본문과 `Idempotency-Key`는 격리와 같고, 지정한 LOT·위치에 그 반품이 격리해 둔 남은 수량까지 폐기한다. 재고·위치 사용량을 줄이고 거래 이력과 감사 로그를 남긴다.
- 요청 수량은 1 이상이어야 하고, 해당 반품의 상품별·전체 누계를 넘을 수 없다. 재입고는 만료되지 않은 LOT만 허용한다.
- 부분 처리 중에는 반품 상태가 `INSPECTING`으로 유지되고, 전체 반품 수량 처리가 끝나면 각각 `RESTOCKED`, `QUARANTINED`, `DISPOSED`로 바뀐다.
- 검수 결과가 처리 종류와 맞지 않거나 현재 상태에서 처리할 수 없으면 `409 INVALID_STATE`다. 수량·요청값 검증 실패는 `400 VALIDATION_FAILED`, 권한 부족은 `403 FORBIDDEN`, 없는 반품·다른 조직 데이터는 `404 NOT_FOUND`다.
- 재입고·격리·폐기 성공 시 해당 처리 수량의 감사 로그를 남긴다.
- 재입고·격리·폐기 요청에는 `Idempotency-Key` 헤더가 필수다. 키는 1~100자여야 한다.
- 같은 반품에 같은 키로 재요청하면 `409 DUPLICATE_REQUEST`를 반환한다. 중복 여부는 처리 종류와 관계없이 반품별로 확인한다.
- 같은 요청을 재시도할 때는 최초 요청과 같은 키를 보내고, 새 처리 요청에는 새 키를 사용한다.
- 예시 헤더: `Idempotency-Key: 7b70b64c-1eb1-438b-9433-7a21b69a56f0`

### 구독·결제

조직 관리자 역할만 구독 신청·해지·환불을 할 수 있다. 상세 규칙은 [구독·결제](../기능/구독-결제.md)를 참고한다.

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/subscription-plans` | 구독 플랜 목록 |
| POST | `/api/subscriptions` | 구독 신청과 첫 결제(플랜 ID·빌링키 전달) |
| GET | `/api/subscriptions/current` | 현재 조직의 구독 상태 조회 |
| POST | `/api/subscriptions/{id}/cancel` | 구독 해지 요청(기간 종료 시 해지) |
| POST | `/api/subscriptions/{id}/resume` | 해지 예정 구독 철회 |
| PATCH | `/api/subscriptions/{id}/billing-key` | 갱신 실패(`PAST_DUE`) 구독의 결제수단 변경. 본문 `{ "billingKey": "..." }` |
| GET | `/api/payments` | 결제·환불 내역 조회 |
| POST | `/api/payments/{id}/refund` | 결제 환불 |
| POST | `/api/payments/webhook` | 포트원 웹훅 수신(서명 검증, 로그인 인증 제외) |

- 결제수단 변경은 `PAST_DUE` 구독만 할 수 있다. 다른 상태이거나 사용할 수 없는 빌링키는 `409 INVALID_STATE`, 갱신 결제가 진행 중이면 `409 DUPLICATE_REQUEST`, 다른 조직의 구독은 `404`, 포트원 조회에 실패하면 `PAYMENT_SERVICE_UNAVAILABLE`이다. 감사 로그 `SUBSCRIPTION_BILLING_KEY_CHANGED`를 남긴다.
- 구독이 유효하지 않으면 업무 변경 API는 `403`과 에러 코드 `SUBSCRIPTION_REQUIRED`를 반환한다.
- 환불 불가·금액 초과·이미 환불된 결제는 `409`를 반환한다.
- 환불 결과를 받지 못한 결제는 `REFUND_PENDING`으로 남는다. 같은 환불 API를 다시 호출하면 포트원 상태를 확인해 이어서 처리한다. 포트원이 취소 실패로 응답하면 `PAID`로 되돌리고 `409`를 반환하므로 다시 신청할 수 있다.
- 첫 결제 결과를 받지 못한 구독은 새 빌링키로 다시 신청할 수 있다. 서버가 이전 결제를 먼저 조회해 결제됐으면 그대로 활성화하고 새로 청구하지 않는다.
- 첫 결제 금액이 플랜 가격과 다르면 `409`를 반환하고, 포트원 결제를 취소한 뒤 `FAILED`로 기록한다. 같은 플랜으로 다시 신청할 수 있다.
- 웹훅 서명 검증 실패는 `400`을 반환한다. 서명이 맞고 금액이 다른 웹훅은 결제 상태를 바꾸지 않고 `200`을 반환한다.

### 게시판 (#124)

API와 React 화면(공지, 인수인계)을 모두 구현했다. 요청 항목과 권한 규칙은 [게시판](../기능/게시판.md)을 따른다.

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/notices` | 공지 목록 |
| GET | `/api/notices/pinned` | 상단 고정 공지 |
| GET | `/api/notices/{id}` | 공지 상세 |
| POST | `/api/notices` | 공지 작성(`ORG_ADMIN`) |
| PATCH | `/api/notices/{id}` | 공지 수정·고정(`ORG_ADMIN`) |
| DELETE | `/api/notices/{id}` | 공지 삭제(`ORG_ADMIN`) |
| GET | `/api/handovers` | 인수인계 목록 |
| GET | `/api/handovers/{id}` | 인수인계 상세와 댓글 |
| POST | `/api/handovers` | 인수인계 작성 |
| PATCH | `/api/handovers/{id}` | 수정(작성자, `ORG_ADMIN`) |
| PATCH | `/api/handovers/{id}/status` | 처리 상태 변경 |
| DELETE | `/api/handovers/{id}` | 삭제(작성자, `ORG_ADMIN`) |
| POST | `/api/handovers/{id}/comments` | 댓글 작성 |
| PATCH | `/api/handovers/{id}/comments/{commentId}` | 댓글 수정(작성자만) |
| DELETE | `/api/handovers/{id}/comments/{commentId}` | 댓글 삭제(작성자, `ORG_ADMIN`) |

#### 요청

| 요청 | 항목 |
|---|---|
| 공지 작성·수정 | `title`(필수, 200자 이하), `content`(필수, 10000자 이하), `pinned`(작성은 생략하면 `false`, 수정은 필수), `displayStartDate`·`displayEndDate`(선택, `yyyy-MM-dd`. 종료일이 시작일보다 빠르면 `400`. 수정에서 보내지 않으면 기간 제한이 지워진다) |
| 인수인계 작성·수정 | `title`(필수, 200자 이하), `content`(필수, 10000자 이하), `category`(필수), `outboundOrderId`(선택, 1 이상. `category`가 `OUTBOUND`일 때만 가능하며 같은 조직의 출고 요청이 아니면 `404`. 수정에서 보내지 않으면 연결이 지워진다) |
| 처리 상태 변경 | `status`(`OPEN`, `DONE`) |
| 댓글 작성·수정 | `content`(필수, 1000자 이하) |
| 공지 목록 조건 | `keyword`, `page`, `size` |
| 인수인계 목록 조건 | `category`, `status`, `writerId`, `keyword`, `mine`, `staleDays`, `page`, `size`. `mine=true`는 내가 쓴 글만이며 `writerId`와 함께 보내면 `mine`이 우선한다. `staleDays=n`은 처리 전(`OPEN`)이고 n일 이상 지난 글만이며 `status`를 무시하고 음수는 `400`이다 |

- 조직 ID와 작성자 ID는 요청에서 받지 않고 로그인 정보에서 정한다.
- 감사 로그를 남긴다: 공지 등록(`NOTICE_CREATED`), 공지 수정(`NOTICE_UPDATED`, 내용이 바뀔 때만), 처리 상태 변경(`HANDOVER_STATUS_CHANGED`, 값이 바뀔 때만), 삭제(`NOTICE_DELETED`, `HANDOVER_DELETED`, `BOARD_COMMENT_DELETED`). 인수인계와 댓글의 작성·수정은 남기지 않는다.
- 목록은 최신순(`createdAt` 내림차순)이며 `sort`는 `createdAt`, `id`만 허용하고 페이징 형식은 `PageResponse`를 따른다.

#### 응답 `data`

| 대상 | 항목 |
|---|---|
| 목록 한 건 | `id`, `title`, `writerId`, `writerName`, `createdAt`, `pinned`, `category`, `status`(공지는 `category`·`status`가 `null`, 인수인계는 `pinned`가 `false`), `stale`(처리 전이고 3일 이상 지난 인수인계는 `true`), `outboundOrderId`(인수인계만, 없으면 `null`), `displayStartDate`·`displayEndDate`(공지만, 없으면 `null`) |
| 상세 | 목록 항목, `content`, `updatedAt`, `comments`(최신순, 공지는 빈 목록). 인수인계 상세·수정·상태 변경 응답에 댓글을 담는다 |
| 댓글 | `id`, `writerId`, `writerName`, `content`, `createdAt`, `updatedAt`(수정한 적 없으면 `null`) |

- 공지 작성·수정의 `category`(`INBOUND`·`INVENTORY`·`OUTBOUND`·`QUALITY`)는 대상 파트 표시이며 생략하거나 `null`이면 전체다. 조회 권한은 바꾸지 않는다.
- `GET /api/notices/pinned`는 오늘이 노출 기간 안인 고정 공지만 돌려준다. 시작일과 종료일 당일도 포함하며 기간이 없으면 항상 나온다. 목록과 상세에서는 기간 밖 공지도 보인다.

#### 상태 코드

| 상황 | 응답 |
|---|---|
| 작성 성공(글·댓글) | `201` |
| 조회·수정·삭제 성공 | `200` |
| 빈 값, 길이 초과 | `400 VALIDATION_FAILED` |
| 권한 없는 작성·수정·삭제 | `403 FORBIDDEN` |
| 없는 글·댓글, 다른 조직, 유형이 다른 주소로 조회 | `404 NOT_FOUND` |

### AI 도우미 (#30)

`wms.assistant.enabled=true`일 때만 등록된다. 기본값은 꺼져 있다. 동작과 실행 방법은 [AI 도우미](../기능/AI-RAG-문서질의.md)를 따른다.

| Method | 경로 | 설명 | 권한 |
|---|---|---|---|
| POST | `/api/assistant/messages` | 지시 해석, 읽기 전용 조회, 문서 답변. 업무 데이터는 바꾸지 않는다 | 로그인 사용자 |
| GET | `/api/assistant/sources` | 검색 대상 문서 파일 이름 목록. 문서 검색이 꺼져 있으면 빈 목록 | 로그인 사용자 |
| POST | `/api/assistant/index/reload` | 문서를 다시 색인하고 저장한 조각 수를 반환. `prod` 프로필에서는 `403` | `ORG_ADMIN` |

#### 요청

`POST /api/assistant/messages`. 나머지 두 API는 요청 본문이 없다.

```json
{
  "message": "수량 20으로 바꿔줘",
  "conversationId": null,
  "screenId": "/assistant-demo",
  "fields": [
    { "fieldId": "quantity", "label": "수량", "type": "NUMBER", "value": "10", "options": [] }
  ]
}
```

- `message`: 필수, 최대 1000자.
- `conversationId`: 최대 100자. 첫 요청에는 `null`. 이어서 말할 때 응답으로 받은 값을 보낸다. 로그인 사용자에 묶이고 만든 지 1시간 뒤 만료된다.
- `screenId`: 필수, 최대 100자.
- `fields`: 필수(빈 배열 가능), 최대 50개. 항목의 `fieldId`·`label`·`type`은 필수이고 `value`·`options`는 선택이다. `fieldId`는 100자, `label`은 200자 이하다. `value`는 10000자 이하, `options`는 500개 이하이고 선택지 하나는 200자 이하다. `type`은 `TEXT`, `NUMBER`, `DATE`, `SELECT`, `DATETIME`.

#### 응답 `data`

```json
{
  "conversationId": "3f1c2a9e-5b7d-4c1e-9a43-0d6f2b8e1a55",
  "type": "CHANGE",
  "changes": [
    { "fieldId": "quantity", "before": "10", "after": "20" }
  ],
  "answer": null,
  "sources": [],
  "warning": null
}
```

- `type`: `CHANGE`(변경안), `ANSWER`(답변), `CLARIFY`(되묻기).
- `changes`: 변경안일 뿐 저장되지 않는다. 화면이 사용자 확인을 받아 입력란에 채우고, 저장은 기존 업무 API로 한다.
- `sources`: 문서 답변의 근거 파일 이름. 없으면 빈 배열.
- `warning`: 검증에서 제외한 변경의 이유 등. 없으면 `null`.
- `sources`의 `data`는 문자열 배열, `index/reload`의 `data`는 정수다.

#### 상태 코드

| 상황 | 응답 |
|---|---|
| `message`·`screenId` 누락, 길이·개수 초과 | `400 VALIDATION_FAILED` |
| 로그인하지 않음 | `401` |
| 다른 사용자의 `conversationId`, 없거나 만료된 `conversationId` | `403 FORBIDDEN` |
| `index/reload`를 `ORG_ADMIN`이 아닌 사용자가 호출하거나 `prod`에서 호출 | `403 FORBIDDEN` |
| 문서 검색이 꺼진 상태의 `index/reload` | `409 INVALID_STATE` |
| 모델 호출·문서 검색·재색인 실패, 응답 시간 초과 | `503 AI_UNAVAILABLE` |

### 운영·감사

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/dashboard/summary` | 입고·출고·재고·임박 상품 요약 |
| GET | `/api/audit-logs` | 상태·수량 변경 감사 로그 |
| GET | `/api/health` | 애플리케이션 상태 확인 |

### 감사 로그 조회

`GET /api/audit-logs`는 로그인한 조직의 감사 로그를 페이징 조회한다. 조직 범위는 로그인 정보에서 적용하며 요청으로 조직 ID를 받지 않는다. 조회 권한은 `ORG_ADMIN`이다.

- 조회 파라미터: 공통 페이징 파라미터 `page`, `size`, `sort`와 대상 필터 `targetType`, `targetId`(모두 선택)
- `targetType`만 보내면 그 유형의 기록을, `targetId`까지 보내면 그 대상 하나의 기록을 조회한다. `targetType` 없이 `targetId`만 보내면 `400 INVALID_REQUEST`다
- 허용 정렬 기준: `createdAt`, `id`, `action`, `targetType`
- 각 로그 항목: `id`, `userId`, `username`, `action`, `targetType`, `targetId`, `changeSummary`, `createdAt`
- 성공 응답은 공통 `ApiResponse<PageResponse<AuditLogRes>>` 형식을 따른다.

주요 감사 행위:

| 영역 | 행위 |
|---|---|
| 계정 | `USER_CREATED`, `USER_STATUS_CHANGED`, `USER_ROLES_CHANGED` |
| 입고 | `INBOUND_CREATED`, `INBOUND_UPDATED`, `INBOUND_CANCELLED`, `INBOUND_INSPECTION_STARTED`, `INBOUND_INSPECTION_CANCELLED`, `INBOUND_INSPECTED`, `INBOUND_CONFIRMED`, `RETURNED_TO_SUPPLIER` |
| 출고처 | `CUSTOMER_CREATED`, `CUSTOMER_UPDATED`, `CUSTOMER_DEACTIVATED`, `CUSTOMER_ACTIVATED` |
| 적치 | `PUTAWAY_STARTED`, `PUTAWAY_PROCESSED`, `PUTAWAY_HELD` |
| 재고 | `INVENTORY_PUTAWAY`, `INVENTORY_RETURN_RESTOCKED`, `INVENTORY_RETURN_QUARANTINED`, `INVENTORY_EXPIRED_QUARANTINED`, `INVENTORY_EXPIRED_DISPOSED`, `INVENTORY_RETURN_QUARANTINE_DISPOSED` |
| 반품 | `RETURN_REGISTERED`, `RETURN_INSPECTION_RECORDED`, `RETURN_RESTOCKED`, `RETURN_DISPOSED`, `RETURN_QUARANTINED`, `RETURN_QUARANTINE_DISPOSED` |
| 실사 | `STOCKTAKE_CLOSED`, `STOCKTAKE_CANCELLED` |
| 기준정보 | `PRODUCT_CATEGORY_CREATED`, `PRODUCT_CATEGORY_UPDATED`, `PRODUCT_CATEGORY_DELETED`, `PRODUCT_CREATED`, `PRODUCT_UPDATED`, `PRODUCT_DELETED`, `STORAGE_LOCATION_CREATED`, `STORAGE_LOCATION_UPDATED`, `STORAGE_LOCATION_DELETED`, `SUPPLIER_CREATED`, `SUPPLIER_UPDATED`, `SUPPLIER_DELETED`, `WAREHOUSE_CREATED`, `WAREHOUSE_UPDATED`, `WAREHOUSE_DELETED` |
| 폐기 신청 | `INVENTORY_DISPOSAL_REQUESTED`, `INVENTORY_DISPOSAL_APPROVED`, `INVENTORY_DISPOSAL_REJECTED`, `INVENTORY_DISPOSAL_PROCESSED` |
| 구독·결제 | `SUBSCRIPTION_ACTIVATED`, `SUBSCRIPTION_RENEWED`, `SUBSCRIPTION_RENEWAL_FAILED`, `SUBSCRIPTION_CANCEL_SCHEDULED`, `SUBSCRIPTION_CANCEL_RESUMED`, `SUBSCRIPTION_CANCELLED`, `SUBSCRIPTION_BILLING_KEY_CHANGED`, `PAYMENT_PAID`, `PAYMENT_FAILED`, `PAYMENT_REFUNDED`, `PAYMENT_REFUND_FAILED` |

## 동시성 기준

- `POST /api/outbound-orders/{id}/allocate`는 LOT 가용 수량을 잠근 뒤 할당한다.
- `POST /api/outbound-orders/{id}/release`는 출고 요청을 잠근 뒤 해제하므로 같은 할당을 두 번 되돌리지 않는다.
- `POST /api/outbound-orders/{id}/confirm`은 출고 요청을 잠근 뒤 확정한다. 동시에 들어온 요청은 하나만 성공하고 나머지는 `409 INVALID_STATE`다.
- 출고 확정은 나가는 LOT를 잠근 뒤 리콜 여부를 확인한다. 리콜 등록이 진행 중이면 끝날 때까지 기다렸다가 `409 INVALID_STATE`로 막는다.
- 출고·입고·적치·조정이 실패하면 상태와 수량 변경이 함께 롤백되어야 한다.
- `POST /api/subscriptions`와 `POST /api/payments/{id}/refund`는 같은 `payment_id`를 한 번만 처리한다.
- `POST /api/payments/webhook`은 `event_id`로 중복 이벤트를 거부한다.
- 갱신 결제 스케줄러가 중복 실행되어도 같은 구독의 같은 기간에는 결제를 한 번만 성공시킨다.
