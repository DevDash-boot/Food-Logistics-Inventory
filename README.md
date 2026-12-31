# 식품 물류센터 WMS

> 수량뿐 아니라 LOT와 유통기한까지 맞아야 하는 식품 재고를, 입고부터 반품까지 한 흐름으로 관리합니다.

[배포 화면](https://devdash-boot.github.io/Food-Logistics-Inventory/) · [API 명세](docs/설계/API-명세.md) · [ERD](docs/설계/ERD.md) · [전체 문서](docs/INDEX.md) · [발표 자료](docs/발표/Flow-WMS-12월31일-발표.pptx)

## 목차

| 서비스 | 설계 | 개발·운영 |
|---|---|---|
| [프로젝트 소개](#프로젝트-소개) | [시스템 구성](#시스템-구성) | [협업과 검증](#협업과-검증) |
| [사용자와 권한](#사용자와-권한) | [핵심 설계](#핵심-설계) | [배포](#배포) |
| [업무 흐름과 기능](#업무-흐름과-기능) | [프로젝트 구조](#프로젝트-구조) | [로컬 실행](#로컬-실행) |
| [팀 구성](#팀-구성) | [문제 해결 기록](#문제-해결-기록) | [선택 기능 설정](#선택-기능-설정) |
| [기술 스택](#기술-스택) | | |

## 프로젝트 소개

식품은 창고에 수량이 남아 있어도 유통기한이 지나면 내보낼 수 없습니다. 같은 상품이라도 LOT마다 기한이 다르고, 여러 사람이 동시에 출고를 처리하면 같은 재고를 두 번 잡을 수 있습니다.

이 프로젝트는 재고를 **상품 · LOT · 보관 위치** 단위로 나누어 관리하는 웹 기반 창고 관리 시스템입니다. 화면보다 먼저 서버가 아래 규칙을 지키도록 만들었습니다.

- 만료된 LOT는 출고 가능 재고에서 제외합니다.
- 이미 할당한 재고는 다른 출고 요청에 다시 할당하지 않습니다.
- 출고 확정은 검수를 마친 뒤 한 번만 처리합니다.
- 모든 수량 변경은 거래 이력으로 남깁니다.
- 반품은 검수 전까지 일반 가용 재고로 돌아가지 않습니다.
- 결제 성공 여부와 금액은 서버가 포트원에 조회해 확인합니다.

**범위에서 제외:** 실제 결제(포트원 테스트 채널만 사용), 소셜 로그인, 메일 발송, 외부 배송 시스템과 물류 설비 연동

## 사용자와 권한

조직 단위로 가입하며, 조직의 첫 계정이 관리자가 됩니다. 업무 데이터는 조직끼리 서로 볼 수 없습니다.

| 역할 | 주로 하는 일 |
|---|---|
| `ORG_ADMIN` | 직원 계정·역할 관리, 재고 조정 승인, 감사 로그 확인, 전체 업무 |
| `INBOUND_STAFF` | 입고 요청, 검수, 확정, 적치 |
| `INVENTORY_STAFF` | 재고·창고 관리, 위치 이동, 실사 |
| `OUTBOUND_STAFF` | 출고 요청, 할당, 피킹, 검수, 확정 |
| `QUALITY_STAFF` | 반품 검수, 재입고·격리·폐기 |

조회는 대부분 로그인한 사용자에게 허용하고, 변경은 담당 역할과 관리자만 할 수 있습니다. 상세 기준은 [API 명세의 역할별 권한](docs/설계/API-명세.md#역할별-권한-13)을 참고합니다.

## 업무 흐름과 기능

```mermaid
flowchart TD
    A[입고 요청] --> B[입고 검수]
    B -->|합격| C[적치]
    B -->|불합격| D[격리·거래처 반송]
    C --> F[가용 재고]
    F --> H[FEFO 할당]
    G[출고 요청] --> H
    H --> I[피킹·출고 검수]
    I --> J[출고 확정·재고 차감]
    J --> K[반품 검수]
    K -->|재판매 가능| F
    K -->|재판매 불가| L[격리·폐기]
```

| 영역 | 기능 |
|---|---|
| 입고 | 입고 요청, LOT별 검수(온도·유통기한), 부분 합격과 미도착 기록, 격리·반송, 부분 적치와 보류 |
| 재고·창고 | 상품·거래처·창고·보관 위치 관리, LOT별 재고와 임박 재고 조회, 위치 이동, 실사와 조정 승인, 거래 이력 |
| 출고 | 출고처 관리, FEFO 할당과 일괄 할당, 피킹·묶음 피킹, 출고 검수, 확정과 거래명세서, 리콜 차단과 LOT 추적 |
| 반품·품질 | 원출고 기준 반품 접수, 검수 후 재입고·격리·폐기, 만료 재고 폐기 승인 |
| 구독·결제 | 플랜 조회, 월 정기결제, 해지·환불, 갱신 실패 처리, 구독 상태에 따른 업무 API 차단 |
| 게시판·공통 | 공지사항, 업무 인수인계와 댓글, 감사 로그, 대시보드, 3D 창고 화면, AI 도우미 |

기능별 상태 흐름과 세부 규칙은 [기능 목록](docs/설계/기능-목록.md)에 정리했습니다.

## 팀 구성

네 명이 업무 영역을 나누어 백엔드와 화면을 함께 맡았습니다.

| 파트 | 담당 업무 |
|---|---|
| A | 입고·검수·격리·반송·적치, 사용자·관리자 |
| B | 상품·창고·보관 위치·LOT 재고, 위치 이동, 실사 |
| C | 출고·FEFO·피킹·확정, 게시판, 공통 응답·예외 처리, Docker·CI/CD, 권한 검사 |
| D | 반품·품질, 감사 로그, 구독·결제 |

## 기술 스택

| 구분 | 사용 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot 4.1, Spring Security, Spring Data JPA, Flyway |
| 인증 | JWT(access·refresh 토큰), BCrypt |
| 데이터베이스 | MySQL(운영·로컬), H2(기본 실행·테스트) |
| 프론트엔드 | React 19, React Router 8, Vite, three.js |
| 결제 | 포트원 테스트 채널, 웹훅 서명 검증 |
| AI | Spring AI, Ollama |
| 문서·테스트 | springdoc-openapi(Swagger UI), JUnit, MockMvc |
| 배포 | Docker, GitHub Actions, AWS ECR·EC2, GitHub Pages |

선택 이유와 대안은 [기술 스택](docs/설계/기술-스택.md)을 참고합니다.

## 시스템 구성

```mermaid
flowchart LR
    U[사용자 브라우저] --> P[GitHub Pages<br/>React 화면]
    P -->|/api + JWT| A[EC2<br/>Spring Boot 컨테이너]
    A --> D[(MySQL)]
    A <-->|결제 조회·웹훅| O[포트원 테스트 채널]
    A -.->|로컬에서만| L[Ollama]
```

화면과 API는 따로 배포합니다. API 서버가 허용한 출처(`CORS_ALLOWED_ORIGINS`)의 화면만 `/api`를 호출할 수 있습니다.

## 핵심 설계

| 주제 | 방식 |
|---|---|
| 재고 수량 | LOT와 위치 조합마다 가용·할당·격리 수량을 분리해 저장 |
| 중복 할당 방지 | 출고 요청과 후보 재고를 정해진 순서로 비관적 잠금 |
| 출고 순서 | 유통기한이 빠른 LOT부터(FEFO). 만료·리콜·최소 잔여 일수 미달은 제외 |
| 이력 | 수량 변경과 거래 이력 저장을 같은 트랜잭션에서 처리 |
| 업무 시각 | 서버 환경과 관계없이 서울 시간 기준 |
| 결제 | 결제 ID와 웹훅 이벤트 ID로 중복 처리를 차단 |
| 응답 형식 | 성공은 `data`·`message`·`timestamp`, 오류는 `code`·`message`·`timestamp`·`errors` |

결정의 배경은 [설계 결정 기록](docs/프로젝트/설계-결정-기록.md)에 남겼습니다.

## 문제 해결 기록

| 문제 | 해결 |
|---|---|
| 할당·해제·확정이 겹치면 교착으로 요청이 실패함 | 잠금 순서를 통일하고 잠그는 범위를 필요한 재고로 좁힘 |
| 리콜 등록과 출고 확정이 겹치면 리콜 LOT가 나갈 수 있음 | 같은 LOT 행을 잠가 처리 순서를 맞춤 |
| 검수 불합격 뒤 확정도 해제도 할 수 없는 요청이 생김 | 빠져나올 수 있는 상태 전환을 추가 |
| 테스트용 H2에서는 통과하고 MySQL에서만 틀림 | 잠금·동시성 시나리오를 MySQL에서도 실행 |

재현 조건과 선택 과정은 [트러블슈팅](docs/가이드/트러블슈팅.md)을 참고합니다.

## 프로젝트 구조

```text
├─ src/main/java/com/foodlogistics
│  ├─ account        가입·로그인·사용자
│  ├─ inbound        입고·검수·적치
│  ├─ inventory      상품·창고·LOT 재고·이동·실사
│  ├─ outbound       출고·할당·피킹·확정·리콜
│  ├─ returnquality  반품·품질·폐기
│  ├─ subscription   구독·결제
│  ├─ board          공지·인수인계
│  ├─ assistant      AI 도우미
│  ├─ dashboard      재고 요약
│  ├─ common         응답·예외·보안·감사 로그
│  └─ demo           시연 데이터
├─ src/main/resources/db/migration   Flyway 스크립트
├─ src/test                          백엔드 테스트
├─ frontend                          React 화면
├─ docs                              설계·기능·가이드 문서
└─ compose.yaml                      로컬·서버 실행 구성
```

### 핵심 데이터 관계

```mermaid
erDiagram
    Product ||--o{ InventoryLot : has
    InventoryLot ||--o{ InventoryBalance : stored_as
    Warehouse ||--o{ StorageLocation : contains
    StorageLocation ||--o{ InventoryBalance : holds
    InventoryBalance ||--o{ InventoryTransaction : changes
    OutboundOrder ||--|{ OutboundLine : contains
    OutboundOrder ||--o{ Allocation : reserves
    InventoryBalance ||--o{ Allocation : allocated_from
    OutboundOrder ||--o{ ReturnOrder : returned_by
```

전체 엔터티는 [ERD](docs/설계/ERD.md)와 [클래스 다이어그램](docs/설계/클래스-다이어그램.md)에 있습니다.

### 화면과 API

| 업무 | 화면 경로 | API 경로 |
|---|---|---|
| 가입·로그인·사용자 | `/signup`, `/login`, `/users` | `/api/organizations`, `/api/auth`, `/api/users` |
| 입고·적치 | `/inbound` | `/api/inbound-orders`, `/api/putaway-tasks` |
| 재고·창고 | `/inventory` | `/api/inventory`, `/api/stocktakes`, `/api/products`, `/api/warehouses` |
| 출고 | `/outbound` | `/api/outbound-orders`, `/api/picking-tasks`, `/api/picking-waves` |
| 반품 | `/returns` | `/api/returns` |
| 구독·결제 | `/subscription` | `/api/subscriptions`, `/api/payments` |

요청·응답 형식은 [API 명세](docs/설계/API-명세.md)를 기준으로 합니다.

## 협업과 검증

- 작업은 Issue를 먼저 만들고 Project 카드로 추적합니다.
- 브랜치는 `feat/<issue>-summary`, `fix/<issue>-summary` 형식을 사용합니다.
- `main`에는 직접 푸시하지 않고, 승인 리뷰 1개 이상을 받은 PR만 병합합니다.
- 공통 파일(응답·예외·보안·설정·DB 마이그레이션) 변경은 PR 전에 팀에 공유합니다.
- 자동 테스트는 영역별 담당자가 관리하고([테스트 전략](docs/테스트/테스트-전략.md)), 화면 흐름은 [수동 테스트](docs/테스트/수동/통합-흐름.md)로 확인해 기록합니다.

```powershell
.\gradlew.bat test
```

MySQL 마이그레이션과 동시성 시나리오는 `.\gradlew.bat mysqlMigrationTest`로 실행합니다. MySQL이 필요합니다.

## 배포

`main`에 병합하면 GitHub Actions가 아래 순서로 실행합니다. 배포 단계는 저장소 변수 `DEPLOY_ENABLED`가 켜져 있을 때만 동작합니다.

1. 백엔드 테스트, MySQL 마이그레이션 검증, 프론트엔드 lint·테스트·빌드
2. 앱 이미지를 ECR에 올리고 EC2에서 교체
3. 서버 배포가 성공하면 화면을 GitHub Pages에 배포

준비 항목과 롤백 절차는 [AWS 배포](docs/가이드/AWS-배포.md)를 참고합니다.

## 로컬 실행

### 준비물

- JDK 21
- Node.js 24
- Docker Desktop (MySQL을 쓰는 경우)

### 환경 변수

`JWT_SECRET`은 기본값이 없어, 설정하지 않으면 앱 실행과 테스트가 실패합니다. 32바이트 이상의 임의 문자열을 직접 정해 넣고, 운영 값은 쓰지 않습니다.

- Docker 실행: `.env`의 `JWT_SECRET=`에 값을 넣습니다.
- IntelliJ 실행: `.env`를 읽지 않으므로 실행 구성의 **환경 변수**에 넣습니다.
- 터미널 실행·테스트: 같은 창에서 먼저 아래를 실행합니다.

```powershell
$env:JWT_SECRET = "local-only-change-this-secret-at-least-32-bytes"
```

`.env`에는 로컬 비밀번호와 연동 키를 넣으며 저장소에 커밋하지 않습니다.

### 1. 백엔드 실행

아래 세 가지 중 하나를 고릅니다.

**H2로 바로 실행**

```powershell
.\gradlew.bat bootRun
```

**MySQL만 Docker로 띄우고 앱은 직접 실행 (개발할 때 권장)**

```powershell
Copy-Item .env.example .env
```

```powershell
docker compose up -d mysql
```

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"; .\gradlew.bat bootRun
```

IntelliJ에서는 실행 구성의 **Spring profiles**에 `local`을 입력합니다. `3306` 포트를 이미 쓰고 있으면 `.env`의 `MYSQL_PORT`를 바꾸고, 앱에도 `SPRING_DATASOURCE_URL`로 같은 포트를 지정합니다.

```text
SPRING_DATASOURCE_URL=jdbc:mysql://localhost:3307/food_logistics?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
```

**앱까지 Docker로 실행**

```powershell
docker compose up --build
```

실행 확인: `http://localhost:8080/api/health`

### 2. 화면 실행

`frontend` 폴더에서 실행하고 `http://localhost:5173`에 접속합니다. 백엔드는 `local` 프로필로 띄우거나 `CORS_ALLOWED_ORIGINS`에 이 주소를 넣어야 합니다.

```powershell
npm ci
```

```powershell
npm run dev
```

첫 화면에서 조직을 가입하면 관리자 계정이 만들어집니다. 시연 데이터가 필요하면 `DEMO_DATA_ENABLED=true`로 백엔드를 실행합니다.

### 3. API 확인

Swagger UI는 `local` 프로필에서만 열립니다. `docker` 프로필과 운영 환경에서는 꺼져 있습니다.

| 용도 | 주소 |
|---|---|
| Swagger UI | http://localhost:8080/swagger-ui/index.html |
| OpenAPI 문서(JSON) | http://localhost:8080/v3/api-docs |

`POST /api/auth/login` 응답의 `Authorization` 헤더에서 토큰을 복사해 **Authorize**에 넣습니다(`Bearer ` 제외). 호출 순서는 [Swagger 사용법](docs/가이드/Swagger-사용법.md)에 정리했습니다.

자세한 설정과 자주 막히는 상황은 [로컬 개발 환경](docs/가이드/로컬-개발-환경.md)을 참고합니다.

## 선택 기능 설정

### 포트원 테스트 결제

`.env`에 `PORTONE_API_SECRET`, `PORTONE_STORE_ID`, `PORTONE_CHANNEL_KEY`, `PORTONE_WEBHOOK_SECRET`을 넣고, 화면에는 `VITE_PORTONE_STORE_ID`를 설정합니다. 테스트 채널 키만 사용합니다. 상세는 [구독·결제](docs/기능/구독-결제.md)를 참고합니다.

### AI 도우미

업무 화면에서 입력을 도와주고, 저장된 데이터를 읽기 전용으로 조회하며, 프로젝트 문서를 근거로 답합니다. 데이터를 직접 저장·수정·삭제하지 않습니다. 기본은 꺼져 있고 배포 서버에서는 동작하지 않습니다.

```powershell
ollama pull qwen3.5:4b
```

```powershell
ollama pull bge-m3
```

`.env`에 `WMS_ASSISTANT_ENABLED=true`, `WMS_ASSISTANT_RAG_ENABLED=true`를 설정합니다. 상세는 [AI 도우미](docs/기능/AI-RAG-문서질의.md)를 참고합니다.
