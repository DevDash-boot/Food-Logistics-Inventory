# WMS API 명세 초안

## 공통 규칙

- Base path: `/api`
- JSON 요청·응답 사용
- 목록 API는 `page`, `size`, `sort`를 지원한다.
- 성공 응답은 HTTP 상태 코드와 자원 정보를 반환한다.
- 검증 실패는 `400`, 권한 부족은 `403`, 대상 없음은 `404`, 상태·재고 충돌은 `409`를 사용한다.
- 모든 재고 변경 API는 처리자와 참조 이력을 남긴다.
- 개발 중에는 `local` 프로필에서 Swagger UI(`/swagger-ui.html`)로 API를 확인한다(#69). 기본 프로필과 `docker` 프로필에서는 꺼져 있다. 그룹은 `1-입고`, `2-재고`, `3-출고`, `4-반품`, `5-사용자`, `6-구독`이며 영역 패키지 기준이다([코드 컨벤션](코드-컨벤션.md)).
- 화면(mustache)은 `/api` 밖의 경로(`/`, `/login` 등)로 제공하며, 이 문서의 JSON 응답 규칙은 `/api`에만 적용한다. 화면을 React SPA로 전환하는 안은 검토 중이며 확정되면 이 설명을 바꾼다([화면 SPA 전환 가이드](../가이드/화면-SPA-전환-가이드.md)).
- `/api/**`는 JWT 인증이 필요하다(#66). 인증 없이 열리는 주소는 아래 "사용자·권한"을 따르고, CSRF는 끈다. 도메인 API의 역할별 권한 검사는 #13에서 적용하며, 적용 현황은 아래 "역할별 권한"을 따른다.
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
| `GET /api/outbound-orders` | `requestedDate`, `id` |
| `GET /api/customers` | `name`, `code`, `id` |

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
- 이 형식은 `/api` 요청과 HTML을 받지 않는 요청에 쓴다. `/api` 밖의 화면 주소를 브라우저(`Accept`에 `text/html`)로 요청하다 실패하면 JSON 대신 에러 화면(`templates/error/404`·`4xx`·`5xx`)을 보여 준다. SPA로 전환하면 화면 오류는 프론트가 처리하고 이 형식은 `/api` 응답에만 쓴다(제안, #96).

### 공통 에러 코드표

| HTTP | code | 사용 상황 |
|---|---|---|
| 400 | `VALIDATION_FAILED` | 필수 값 누락, 형식·범위 오류, 잘못된 페이징·정렬 값 |
| 400 | `INVALID_REQUEST` | JSON 파싱 실패, 파라미터 타입 불일치(검색 조건 객체 포함), 필수 쿼리 파라미터·헤더 누락, 표에 없는 그 밖의 요청 오류 |
| 401 | `UNAUTHORIZED` | 로그인이 필요함. access 토큰이 없거나 서명이 틀리거나 형식이 잘못됨 |
| 401 | `ACCESS_TOKEN_EXPIRED` | access 토큰의 서명은 맞지만 만료됨. 클라이언트가 재발급을 시도하는 신호다 |
| 401 | `LOGIN_FAILED` | 로그인 실패. 로그인 ID가 없거나 비밀번호가 틀린 경우를 같은 응답으로 돌려준다 |
| 401 | `REFRESH_TOKEN_INVALID` | refresh 토큰이 없거나 만료됐거나 이미 사용·폐기됨. 다시 로그인해야 한다 |
| 403 | `FORBIDDEN` | 로그인했지만 역할 권한이 없음 |
| 403 | `SUBSCRIPTION_REQUIRED` | 구독이 유효하지 않아 업무 변경 API를 차단함 |
| 404 | `NOT_FOUND` | 대상 자원이 없음. 다른 조직의 자원도 존재 여부를 숨기려고 `404`로 응답한다 |
| 405 | `METHOD_NOT_ALLOWED` | 지원하지 않는 HTTP 메서드 |
| 406 | `NOT_ACCEPTABLE` | `Accept`로 요청한 응답 형식(JSON 외)을 만들 수 없음. 본문 없이 상태 코드만 전달될 수 있다 |
| 409 | `CONFLICT` | 중복 등록 등 일반적인 상태 충돌, 서비스 검사를 지나친 DB 무결성 제약 위반 |
| 409 | `INVALID_STATE` | 현재 상태에서 허용하지 않는 전이(이미 확정된 출고 재확정 등) |
| 409 | `DUPLICATE_REQUEST` | 같은 요청·같은 결제·같은 웹훅 이벤트의 중복 처리 |
| 409 | `INSUFFICIENT_STOCK` | 가용 재고 부족(만료 LOT·다른 요청에 할당된 수량 제외 후) |
| 415 | `MEDIA_TYPE_NOT_SUPPORTED` | 지원하지 않는 요청 본문 형식(`Content-Type`). JSON 본문 API는 `application/json`만 받는다 |
| 500 | `INTERNAL_SERVER_ERROR` | 예상하지 못한 서버 오류 |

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

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/organizations` | 조직 가입과 최초 조직 관리자 생성(인증 제외) |
| POST | `/api/auth/login` | 로그인하고 access·refresh 토큰을 응답 헤더로 발급(인증 제외) |
| POST | `/api/auth/refresh` | 본문의 refresh 토큰으로 access 토큰 재발급(인증 제외). 쓴 refresh 토큰은 지우고 새 것으로 교체한다 |
| POST | `/api/auth/logout` | 본문의 refresh 토큰을 서버에서 삭제한다(인증 제외). 없는 토큰이어도 성공으로 응답한다 |
| GET | `/api/users/me` | 현재 사용자와 역할 조회 |
| GET | `/api/users` | 관리자용 사용자 목록(같은 조직만) |
| POST | `/api/users` | 관리자가 사용자 계정 생성 |
| PATCH | `/api/users/{id}/status` | 관리자가 사용자 활성·비활성 전환 |
| PATCH | `/api/users/{id}/roles` | 사용자 역할 변경 |

소셜 로그인과 이메일 인증은 제공하지 않는다. 내부 인증 방식은 JWT 기반으로 최소한으로 구현하며 세션(쿠키)은 사용하지 않는다. 웹 화면과 이후 핸디 스캐너·모바일 단말이 같은 방식으로 호출한다.

- **발급**: 로그인에 성공하면 응답 헤더 `Authorization: Bearer <access 토큰>`과 `Refresh-Token: <refresh 토큰>`으로 돌려주고, 본문에는 사용자 정보(`id`, `loginId`, `name`)만 담는다. 비밀번호와 토큰은 본문에 넣지 않는다. 브라우저 JS가 헤더를 읽을 수 있도록 CORS 설정에서 두 헤더를 노출한다. CORS는 화면과 API의 출처가 다른 SPA 전환 때 도입하며(#94), 같은 출처의 mustache 화면에서는 필요하지 않다.
- **access 토큰**: JWT(HS512 서명), 기준 만료 30분이다. 클레임은 `sub`(로그인 ID), `iat`, `exp`, `id`(사용자 번호)와 조직·역할 식별에 필요한 값만 담고, 비밀번호·개인정보는 넣지 않는다. 인증이 필요한 `/api` 요청은 `Authorization: Bearer <access 토큰>` 헤더로 보낸다.
- **refresh 토큰**: 추측할 수 없는 무작위 문자열(UUID)이며 서버 DB(`refresh_token_tb`)에 저장한다. 기준 만료는 14일이고 쿠키로 보내지 않는다. 재발급·로그아웃 요청은 본문 `{"refreshToken": "..."}`으로 보낸다.
- **재발급**: access 토큰이 만료되면 `401 ACCESS_TOKEN_EXPIRED`를 받고, 클라이언트는 `/api/auth/refresh`로 새 토큰을 받아 요청을 다시 보낸다. 재발급할 때마다 쓴 refresh 토큰을 지우고 새 refresh 토큰을 준다(교체). 새 access 토큰의 역할은 DB의 현재 값을 읽어 만든다. 서명이 틀린 토큰은 만료 여부와 관계없이 `401 UNAUTHORIZED`다.
- **폐기**: 로그아웃하면 그 refresh 토큰을 지운다. 사용자 비밀번호를 바꾸거나 계정을 비활성화하면 그 사용자의 refresh 토큰을 모두 지운다. 이미 발급된 access 토큰은 만료까지 유효하다. 역할 변경은 refresh 토큰을 지우지 않으며, 다음 재발급부터 새 역할이 반영된다.
- **요청 처리**: 인증 필터는 잘못된 토큰이어도 요청을 막지 않고 인증 정보만 넣지 않는다. 막는 일은 주소 규칙이 한다. 인증 없이 열리는 주소는 `/api/organizations`, `/api/auth/login`, `/api/auth/refresh`, `/api/auth/logout`, 화면 경로이고, 나머지 `/api/**`는 인증이 필요하다. 서버는 세션을 만들지 않는다(STATELESS).
- **필터 단계 오류**: 필터에서 발생한 `401`·`403`은 `GlobalExceptionHandler`에 도달하지 않으므로 인증 진입점과 접근 거부 핸들러가 같은 `ErrorResponse` 형식으로 직접 응답한다.
- 토큰 값은 로그·응답 메시지·문서에 남기지 않는다. 서명 키는 환경 변수로만 주입한다. 화면은 access·refresh 토큰을 `sessionStorage`에 두고 `/api` 호출 때 헤더에 실으며, 화면 경로 자체는 인증 없이 열린다([기술 스택](기술-스택.md)). SPA로 전환하면 토큰 보관 방식을 다시 검토한다(#93).
- 만료 시간은 설정 값(`app.jwt.*`)이며 위 값은 기준이다.
- 이 단계에서는 이미 사용한 refresh 토큰의 재사용 탐지와 access 토큰 차단 목록을 구현하지 않는다([기술 스택](기술-스택.md) 확장 과제).

사용자·역할 변경은 `ORG_ADMIN`만 할 수 있고, 모든 조회·변경은 사용자의 조직 범위로 제한한다. 역할별 권한은 [기능 목록](기능-목록.md) 14장을 따른다.

#### 역할별 권한 (#13)

원칙: 조회(`GET`)는 로그인한 사용자 전체에게 허용하고, 변경은 담당 역할과 `ORG_ADMIN`만 허용한다. 권한이 없으면 `403 FORBIDDEN`, 인증이 없으면 `401`이다. 다른 조직의 데이터는 역할과 관계없이 접근할 수 없다.

| Method | Path | 허용 역할 | 적용 |
|---|---|---|---|
| POST | `/api/users` | `ORG_ADMIN` | 적용 |
| POST | `/api/outbound-orders/**` (등록·취소·할당·해제·검수·확정) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| PATCH | `/api/outbound-orders/**` (수량 수정) | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/customers` | `OUTBOUND_STAFF`, `ORG_ADMIN` | 적용 |
| POST | `/api/returns/**` | `QUALITY_STAFF`, `ORG_ADMIN` | 적용 |
| GET | `/api/audit-logs` | `ORG_ADMIN` | 미적용 |

- "미적용"인 API는 지금 로그인만 하면 호출할 수 있다.
- 입고(`INBOUND_STAFF`)·재고와 기준정보(`INVENTORY_STAFF`)·피킹(`OUTBOUND_STAFF`) 변경 API는 구현할 때 `SecurityConfig` 규칙과 이 표를 함께 추가한다.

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
- `requestedDate`는 신청 시각(`Asia/Seoul` 기준) 기준으로 가장 이른 출고일 이후여야 한다. 오전 12시 이전에 신청하면 오늘부터, 12시 이후에 신청하면 내일부터 요청할 수 있다. 그보다 이른 날짜면 `400 VALIDATION_FAILED`다.
- `customerId`(출고처)는 필수다. 없으면 `400 VALIDATION_FAILED`(필드 `customerId`), 같은 조직에 없는 출고처면 `404 NOT_FOUND`, 사용 중지된 출고처면 `400 VALIDATION_FAILED`다.
- 같은 상품은 한 라인으로만 요청한다. 같은 `productId`가 두 번 있으면 `400 VALIDATION_FAILED`다.
- `requestedQuantity`는 1 이상이어야 하고, 상품은 같은 조직의 활성 상품이어야 한다.
- 응답은 `201 Created`이며 `data`에 `id`, `status`(`REQUESTED` 또는 재고 부족 시 `WAITING_STOCK`), `requestedDate`, `customerId`, `customerName`, `lines`를 담는다. 목록·상세 조회 응답에도 `customerId`, `customerName`이 들어간다.

출고처 등록(`POST /api/customers`, #8). 같은 조직 안에서 `code`가 겹치면 `409 CONFLICT`다.

```json
{ "code": "C001", "name": "가나마트", "address": "서울시 ..." }
```

- `code`(최대 50자)와 `name`(최대 100자)은 필수, `address`(최대 255자)는 선택이다.
- 응답은 `201 Created`이며 `data`에 `id`, `code`, `name`, `address`, `active`(등록 시 `true`)를 담는다.
- 출고처 검색(`GET /api/customers?keyword=&active=&page=&size=`)은 `keyword`로 이름·코드 일부를 찾고, 결과를 페이지 응답으로 돌려준다.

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

출고 요청 취소(`POST /api/outbound-orders/{id}/cancel`, #8). 요청 본문은 없다.

- `REQUESTED`·`WAITING_STOCK` 상태에서만 취소할 수 있고, 취소하면 `CANCELLED`가 된다. 그 밖의 상태(이미 취소된 요청 포함)는 `409 INVALID_STATE`다.
- 부분 할당으로 `WAITING_STOCK`이어도 `ALLOCATED` 할당이 남아 있으면 취소할 수 없고 `409 INVALID_STATE`다. 먼저 `release`로 할당을 해제해야 한다. (#6)
- 취소된 요청은 수정·할당(#6)할 수 없다.
- 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다.
- 응답은 `200 OK`이며 `data`는 등록 응답과 같은 구조다.

출고 요청 재고 확인(`GET /api/outbound-orders/{id}/stock-check`, #8). 요청 본문은 없다.

- 조회 전용이다. 요청 상태(`status`)와 수량은 바꾸지 않는다. 상태 판단은 등록·수정 시 `applyStockCheck`가 한다.
- 요청 상태와 관계없이 조회할 수 있다(`REQUESTED`·`WAITING_STOCK`·`ALLOCATED`·`CANCELLED` 등 모든 상태 허용).
- 상품별 출고 가능 수량은 B의 재고 계약(`ShippableStockPort`)으로 가져온다. 만료 LOT·격리·할당된 수량은 제외한 값이다. 출고 요청일 기준으로 출고 허용 잔여 일수(#5 정책값)에 못 미치는 LOT도 제외하며, 판정 규칙과 계약 형태는 #6에서 확정한다.
- `shortage`는 `max(0, requestedQuantity - availableQuantity)`다.
- `allAvailable`은 모든 라인의 `shortage`가 0이면 `true`다.
- 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다.
- 응답은 `200 OK`이며 `data`는 다음과 같다.

```json
{
  "id": 1,
  "allAvailable": false,
  "lines": [
    { "lineId": 10, "productId": 1, "requestedQuantity": 20, "availableQuantity": 15, "shortage": 5 }
  ]
}
```

FEFO 재고 할당(`POST /api/outbound-orders/{id}/allocate`, #6). 요청 본문은 없다.

- `REQUESTED`·`WAITING_STOCK` 상태에서만 할당할 수 있다. 그 밖의 상태는 `409 INVALID_STATE`다.
- 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다.
- 모든 라인이 충족되면 출고 요청은 `ALLOCATED`가 된다. 재고가 부족하면 가능한 만큼 할당하고 `WAITING_STOCK`이 된다.
- 이미 `ALLOCATED` 상태인 할당이 있으면 다시 할당하지 않고 기존 결과를 돌려준다. 부분 할당(`WAITING_STOCK`) 뒤에는 부족분만 추가 할당하지 않는다. 부족분은 할당을 해제(`release`)한 뒤 다시 할당한다.
- 할당 대상 LOT는 출고 요청일(`requestedDate`의 날짜)을 기준으로 고른다. 유통기한까지 남은 일수가 상품의 출고 허용 잔여 일수(`minShippableDays`, #5)보다 적은 LOT와 격리 LOT, 가용 수량이 0인 LOT는 제외한다. 잔여 일수가 기준과 같으면 포함한다. `minShippableDays`가 0이면 유통기한 당일까지 출고할 수 있고, 유통기한이 출고 요청일보다 이르면(만료) 제외한다.
- 대상 LOT는 유통기한 오름차순(같으면 LOT id, 위치 재고 id 순)으로 분할 할당하고, 가용 수량을 넘겨 할당하지 않는다.
- 동시 요청은 출고 요청과 후보 재고를 잠가 처리하므로 같은 재고가 중복·초과 할당되지 않는다. 중간에 실패하면 재고 수량과 할당이 함께 롤백된다.
- 응답은 `200 OK`이며 `data`는 다음과 같다. 바깥 `status`는 출고 요청 상태, `allocations[].status`는 할당 상태다.

```json
{
  "outboundOrderId": 1,
  "status": "ALLOCATED",
  "allocations": [
    { "id": 100, "outboundLineId": 10, "inventoryBalanceId": 5, "inventoryLotId": 3, "quantity": 20, "status": "ALLOCATED" }
  ]
}
```

할당 결과 조회(`GET /api/outbound-orders/{id}/allocations`, #6). 응답은 `200 OK`이며 `data`는 위 `allocations`와 같은 구조의 배열이다. 할당이 없으면 빈 배열이고, 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다.

할당 해제(`POST /api/outbound-orders/{id}/release`, #6). 요청 본문은 없다.

- `ALLOCATED` 상태인 할당을 모두 `RELEASED`로 바꾸고, 할당 수량을 가용 수량으로 되돌린다. 출고 요청은 `REQUESTED`가 된다.
- 해제할 `ALLOCATED` 할당이 없으면 `409 INVALID_STATE`다. 요청이 없거나 다른 조직의 요청이면 `404 NOT_FOUND`다.
- 응답은 `200 OK`이며 `data`는 할당 응답과 같은 구조다. 바깥 `status`는 `REQUESTED`, `allocations[].status`는 `RELEASED`다.
- 해제 뒤에 다시 `allocate`를 호출해 재할당할 수 있다.

### 식품 기능 추가분 (제안)

식품 WMS 기능 논의로 추가한 요청·응답 항목이다. 필드·경로 이름은 **제안**이며, 담당 파트가 이미 진행 중인 구현(브랜치·PR·코드)에서 다른 이름을 쓰고 있으면 그 이름을 기준으로 이 문서와 [ERD](ERD.md)를 고친다. 고칠 때는 관련 이슈에도 바뀐 이름을 적는다.

입고 검수 결과 등록(`POST /api/inbound-orders/{id}/inspection`, #2)에 측정 온도를 더한다.

```json
{ "result": "FAILED", "reason": "TEMPERATURE_OUT_OF_RANGE", "measuredTemperature": 15.5 }
```

- 허용 온도 범위와 온도 입력 필수 여부는 #2에서 정한다(참고: 냉장 0~10℃, 냉동 -18℃ 이하, 상온은 기록만).
- 범위를 벗어난 온도로 합격(`PASSED`)을 요청하면 `400 VALIDATION_FAILED`다.

상품 등록·수정(`POST /api/products`, `PATCH /api/products/{id}`, #5)에 유통기한 정책값을 더한다.

```json
{ "imminentDays": 7, "minShippableDays": 3 }
```

- 둘 다 0 이상의 정수이고, 보내지 않으면 기본값을 쓴다. 기본값은 #5에서 정한다.
- `minShippableDays`의 출고 적용(출고 요청일 기준 판정)은 #6에서 한다.

출고 요청 등록의 출고처(`customerId`, 필수)와 출고처 등록·검색 API는 구현되어 위 구현 예시에 반영했다(#8).

LOT별 출고처 추적(`GET /api/outbound-orders/lot-trace?lotId=`, #8). 출고 확정(`SHIPPED`)된 건만 돌려준다. 다른 조직의 LOT이면 `404 NOT_FOUND`다.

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
| GET | `/api/suppliers` | 거래처 검색 |
| POST | `/api/products` | 상품 등록(유통기한 정책값 `imminentDays`·`minShippableDays` 선택 입력, #5) |
| GET | `/api/products` | 상품 검색·목록 |
| GET | `/api/products/{id}` | 상품 상세 |
| PATCH | `/api/products/{id}` | 상품 수정·사용 중지(유통기한 정책값 수정 포함) |
| POST | `/api/warehouses` | 물류센터 등록 |
| GET | `/api/warehouses/{id}/locations` | 보관 위치 목록 |
| POST | `/api/warehouses/{id}/locations` | 보관 위치 등록 |
| GET | `/api/storage-locations` | 창고·보관 유형·사용 여부로 보관 위치 검색(#29) |

### 입고·검수

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/inbound-orders` | 입고 요청 등록 |
| GET | `/api/inbound-orders` | 입고 요청 목록·상태 검색 |
| GET | `/api/inbound-orders/{id}` | 입고 요청 상세 |
| POST | `/api/inbound-orders/{id}/inspection` | 입고 검수 결과 등록(측정 온도 `measuredTemperature` 포함, 허용 범위 밖이면 온도 불량 불합격, #2) |
| POST | `/api/inbound-orders/{id}/confirm` | 입고 확정 및 LOT 생성 |
| POST | `/api/inbound-orders/{id}/reject` | 불합격 수량 격리(`QualityHold` 생성) |
| POST | `/api/inbound-orders/{id}/return-to-supplier` | 격리된 불합격 수량 거래처 반송 확정 |

### 적치

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/putaway-tasks` | 적치 작업 목록 |
| GET | `/api/putaway-tasks/{id}` | 적치 작업 상세 |
| POST | `/api/putaway-tasks/{id}/start` | 적치 시작 |
| POST | `/api/putaway-tasks/{id}/complete` | 적치 완료 및 위치 재고 반영 |
| POST | `/api/putaway-tasks/{id}/hold` | 적치 보류 |

### 재고·실사

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/inventory` | 상품·LOT·위치별 재고 조회(`status=QUARANTINED`로 격리 재고 조회) |
| GET | `/api/inventory/locations/{locationId}` | 특정 위치의 LOT별 재고 조회(#29) |
| GET | `/api/inventory/expiring` | 유통기한 임박 재고 조회(상품의 `imminentDays` 기준, #5) |
| GET | `/api/inventory/lots/{lotNumber}` | LOT 상세 재고 조회 |
| GET | `/api/inventory/movements` | 재고 이동 이력 조회 |
| POST | `/api/inventory/movements` | 위치 이동 요청 |
| POST | `/api/inventory/movements/{id}/complete` | 위치 이동 완료 |
| POST | `/api/inventory/movements/{id}/cancel` | 위치 이동 취소 |
| POST | `/api/stocktakes` | 재고실사 생성 |
| POST | `/api/stocktakes/{id}/complete` | 실사 완료 및 차이 계산 |
| POST | `/api/inventory/adjustments` | 재고 조정 |
| GET | `/api/inventory/transactions` | 재고 거래 이력 조회 |

### 출고·FEFO·피킹

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/outbound-orders` | 출고 요청 등록(출고처 `customerId` 필수, #8) |
| GET | `/api/outbound-orders` | 출고 요청 목록 |
| GET | `/api/outbound-orders/{id}` | 출고 요청 상세 |
| PATCH | `/api/outbound-orders/{id}/lines/{lineId}` | 출고 요청 상품 수량 수정(할당 전만) |
| POST | `/api/outbound-orders/{id}/cancel` | 출고 요청 취소(할당 전만) |
| GET | `/api/outbound-orders/{id}/stock-check` | 출고 요청 상품별 출고 가능 재고 확인(조회 전용) |
| POST | `/api/outbound-orders/{id}/allocate` | FEFO 재고 할당 |
| GET | `/api/outbound-orders/{id}/allocations` | LOT 할당 결과 조회 |
| POST | `/api/outbound-orders/{id}/release` | 할당 해제(해제 후 재할당, #6) |
| GET | `/api/outbound-orders/lot-trace?lotId=` | LOT별 출고처 추적(출고 확정 건만, #8) |
| POST | `/api/customers` | 출고처 등록(#8) |
| GET | `/api/customers` | 출고처 검색·목록(#8) |
| GET | `/api/picking-tasks` | 피킹 작업 목록 |
| POST | `/api/picking-tasks/{id}/complete` | 피킹 완료 |
| POST | `/api/outbound-orders/{id}/inspection` | 출고 검수 |
| POST | `/api/outbound-orders/{id}/confirm` | 출고 확정 및 재고 차감 |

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

### 구독·결제

조직 관리자 역할만 구독 신청·해지·환불을 할 수 있다. 상세 규칙은 [구독·결제](../기능/구독-결제.md)를 참고한다.

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/subscription-plans` | 구독 플랜 목록 |
| POST | `/api/subscriptions` | 구독 신청과 첫 결제(플랜 ID·빌링키 전달) |
| GET | `/api/subscriptions/current` | 현재 조직의 구독 상태 조회 |
| POST | `/api/subscriptions/{id}/cancel` | 구독 해지 요청(기간 종료 시 해지) |
| POST | `/api/subscriptions/{id}/resume` | 해지 예정 구독 철회 |
| GET | `/api/payments` | 결제·환불 내역 조회 |
| POST | `/api/payments/{id}/refund` | 결제 환불 |
| POST | `/api/payments/webhook` | 포트원 웹훅 수신(서명 검증, 로그인 인증 제외) |

- 구독이 유효하지 않으면 업무 변경 API는 `403`과 에러 코드 `SUBSCRIPTION_REQUIRED`를 반환한다.
- 환불 불가·금액 초과·이미 환불된 결제는 `409`를 반환한다.
- 결제 금액 불일치와 서명 검증 실패는 `400`을 반환한다.

### 운영·감사

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/dashboard/summary` | 입고·출고·재고·임박 상품 요약 |
| GET | `/api/audit-logs` | 상태·수량 변경 감사 로그 |
| GET | `/api/health` | 애플리케이션 상태 확인 |

## 동시성 기준

- `POST /api/outbound-orders/{id}/allocate`는 LOT 가용 수량을 잠근 뒤 할당한다.
- `POST /api/outbound-orders/{id}/release`는 출고 요청을 잠근 뒤 해제하므로 같은 할당을 두 번 되돌리지 않는다.
- `POST /api/outbound-orders/{id}/confirm`은 중복 확정을 거부한다.
- 출고·입고·적치·조정이 실패하면 상태와 수량 변경이 함께 롤백되어야 한다.
- `POST /api/subscriptions`와 `POST /api/payments/{id}/refund`는 같은 `payment_id`를 한 번만 처리한다.
- `POST /api/payments/webhook`은 `event_id`로 중복 이벤트를 거부한다.
- 갱신 결제 스케줄러가 중복 실행되어도 같은 구독의 같은 기간에는 결제를 한 번만 성공시킨다.
