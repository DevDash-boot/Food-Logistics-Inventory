# 식품 물류센터 재고·입출고 관리 시스템

식품 물류센터의 입고, 검수, 적치, 보관, LOT별 재고, FEFO 출고, 반품 및 품질 상태를 관리하는 WMS 프로젝트입니다.

## 프로젝트 목표

- 입고부터 출고·반품까지의 물류 흐름을 하나의 시스템으로 관리합니다.
- LOT와 유통기한을 기준으로 재고를 추적합니다.
- FEFO(유통기한 임박 상품 우선 출고)로 출고 재고를 할당합니다.
- 동시 출고 요청으로 인한 중복 할당과 재고 차감을 방지합니다.
- 전산 재고와 실재고의 차이를 실사·조정 이력으로 관리합니다.

## 핵심 업무 흐름

```mermaid
flowchart TD
    A[입고 요청] --> B[입고 검수]
    B -->|합격| C[적치 대기]
    B -->|불합격| D[격리·거래처 반송]
    C --> E[보관 위치 배정·적치 완료]
    E --> F[가용 재고 반영]
    F --> G[출고 요청]
    G --> H[FEFO 재고 할당]
    H --> I[피킹·출고 검수]
    I --> J[출고 확정·재고 차감]
    J --> K[반품 검수]
    K -->|재판매 가능| E
    K -->|재판매 불가| L[격리·폐기]
```

## 구현 범위

### 포함

- 거래처·상품·창고·보관 위치 관리
- 입고 요청·검수·입고 확정
- 불합격 상품 격리·반송
- 적치·보관 위치별 재고 관리
- LOT·유통기한별 재고 조회
- FEFO 할당과 동시성 제어
- 출고 요청·피킹·출고 검수·출고 확정
- 반품 검수·재입고·격리·폐기
- 재고 실사·조정·감사 로그
- 구독 플랜·월 정기결제·해지·환불 (포트원 테스트 결제)
- 조직 공지사항·업무 인수인계 게시판
- Docker·CI/CD·AWS 개발 환경 배포

### 제외

- 소셜 로그인
- 메일 발송
- 실제 결제(포트원 운영 채널)
- 외부 배송 시스템 연동
- 자동화 물류 설비 연동
- 다중 서버 간 실시간 재고 동기화

## 기술 방향

- 백엔드 중심으로 핵심 업무와 재고 정합성을 우선 구현합니다.
- 프론트엔드는 팀 에이전트를 활용해 2D 운영 화면을 구현합니다.
- 핵심 기능과 문서·배포가 완료된 후 여유가 있으면 Three.js 기반 3D 창고 시각화를 검토합니다.
- 모든 재고 수량 변경은 트랜잭션과 거래 이력으로 검증합니다.

## 담당 파트

| 파트 | 담당 범위 |
|---|---|
| A | 입고·검수·격리·반송·적치, 사용자·관리자 |
| B | 상품·창고·보관 위치·LOT·재고·실사 |
| C | 출고 요청·FEFO·피킹·출고 확정, 공통 응답·예외 처리, Docker·CI/CD, 권한 검사(#13 협업), 게시판 |
| D | 반품·품질 판정·재입고·폐기, 감사 로그(#13), 구독·결제 |

## 문서

전체 문서 목록과 문서별 요약·키워드는 [docs/INDEX.md](docs/INDEX.md)에 있습니다. 자주 보는 문서는 아래와 같습니다.

- [프로젝트 개요](docs/프로젝트/프로젝트-개요.md)
- [도메인 모델](docs/설계/도메인-모델.md)
- [ERD](docs/설계/ERD.md)
- [API 명세](docs/설계/API-명세.md)
- [코드 컨벤션](docs/설계/코드-컨벤션.md)
- [클래스 다이어그램](docs/설계/클래스-다이어그램.md)
- [기술 스택](docs/설계/기술-스택.md)
- [설계 결정 기록](docs/프로젝트/설계-결정-기록.md)
- [작업 분배](docs/프로젝트/작업-분배.md)
- [기능 목록](docs/설계/기능-목록.md)
- [구독·결제](docs/기능/구독-결제.md)
- [팀 작업 규칙](docs/프로젝트/팀-작업-규칙.md)
- [AWS 배포](docs/가이드/AWS-배포.md)
- [트러블슈팅](docs/가이드/트러블슈팅.md)
- [12월 개발 일정](docs/프로젝트/개발-일정.md)

## 실행 예정 환경

```text
로컬: Docker Compose + Spring Boot + MySQL
CI: GitHub Actions
배포: AWS 개발 환경 (RDS·S3는 팀 논의 후 결정하는 선택 항목)
알림: Discord Webhook (DISCORD_WEBHOOK_URL)
```

## 로컬 실행

### 필수 환경 변수: `JWT_SECRET`

`JWT_SECRET`은 기본값이 없어, 설정하지 않으면 앱 실행과 테스트가 실패합니다. 32바이트 이상의 임의 문자열을 직접 정해 넣고, 운영 값은 쓰지 않습니다.

- Docker 실행: `.env`의 `JWT_SECRET=`에 값을 넣습니다.
- IntelliJ 실행: `.env`를 읽지 않으므로 실행 구성의 **환경 변수**에 넣습니다.
- 터미널 실행·테스트: 먼저 같은 창에서 아래를 실행합니다.

```powershell
$env:JWT_SECRET = "local-only-change-this-secret-at-least-32-bytes"
```

### H2 기본 실행

```powershell
.\gradlew.bat bootRun
```

### Docker + MySQL 실행

```powershell
Copy-Item .env.example .env
docker compose up --build
```

실행 확인:

```text
http://localhost:8080/api/health
```

`.env`에는 로컬 비밀번호와 연동 정보(포트원 테스트 채널 키 포함)를 넣으며 저장소에 커밋하지 않습니다. 운영 비밀값은 GitHub Secrets 또는 AWS Secrets Manager에서 관리합니다.

## API 확인: Swagger UI

화면 없이 브라우저에서 API를 확인하고 호출해 볼 수 있습니다. springdoc-openapi를 사용하며 **`local` 프로필에서만** 열립니다. 기본 설정과 `docker` 프로필, 운영 환경에서는 Swagger UI와 `/v3/api-docs`가 꺼져 있고 접근할 수 없습니다.

### 처음 한 번만

1. 최신 브랜치를 받은 뒤 Gradle을 동기화합니다. (springdoc 의존성이 추가되었습니다.)
2. 로컬 MySQL을 Docker로 실행합니다.

```powershell
Copy-Item .env.example .env
docker compose up -d mysql
```

`3306` 포트를 이미 다른 MySQL이 쓰고 있다면 `.env`에서 `MYSQL_PORT=3307`처럼 바꾸고, 아래 3번의 접속 URL 포트도 같은 값으로 맞춥니다. `.env`는 커밋하지 않습니다.

### 앱 실행 (IntelliJ)

1. 실행 구성(Edit Configurations)(디버그 옆의 세로 점3개 > 편집)의 **Spring profiles** 칸에 `local`을 입력하고, **환경 변수** 칸에 `JWT_SECRET`을 추가합니다.
2. 기본 포트(3306)가 아니라면 **환경 변수** 칸에 접속 URL을 추가합니다. (포트 3307 예시)

```text
SPRING_DATASOURCE_URL=jdbc:mysql://localhost:3307/food_logistics?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
```

3. 앱을 실행하고 로그에 `The following 1 profile is active: "local"`이 보이는지 확인합니다.

터미널에서 실행하려면 다음과 같이 합니다.

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"; .\gradlew.bat bootRun
```

### 접속 주소

| 용도 | 주소 |
|---|---|
| Swagger UI | http://localhost:8080/swagger-ui/index.html (`/swagger-ui.html`도 리다이렉트됨) |
| OpenAPI 문서(JSON) | http://localhost:8080/v3/api-docs |

### 참고

- 컨트롤러가 없으면 `No operations defined in spec!`이 보이는 것이 정상입니다. 새 API는 설정 변경 없이 자동으로 목록에 나타납니다.
- 문서에는 비밀번호·토큰·포트원 키 같은 민감 정보를 예시로 넣지 않습니다.
- 인증이 필요한 API는 `POST /api/auth/login` 응답의 `Authorization` 헤더에서 토큰을 복사해 Swagger UI의 **Authorize**에 입력한 뒤 호출합니다. (`Bearer ` 접두어는 빼고 토큰만 입력)
- 모든 API의 `default` 응답은 공통 에러 형식(`code`, `message`, `timestamp`, `errors`)입니다.

## 선택 기능: 문서 질의 RAG

핵심 WMS가 완료된 후 여유가 있으면 Spring AI 기반의 낮은 수준의 RAG 기능을 추가할 수 있습니다.

- WMS 문서·README·Issue를 검색해 운영 규칙을 답변합니다.
- 답변에는 출처 문서와 Issue를 표시합니다.
- 재고 변경·입고 확정·출고 확정 등 업무 API는 호출하지 않습니다.
- 실시간 재고 판단이나 자율 에이전트 기능은 범위에서 제외합니다.
- 상세 설계는 [AI-RAG 문서 질의](docs/기능/AI-RAG-문서질의.md)를 참고합니다.

## 협업 규칙

1. 작업 전에 관련 Issue와 브랜치를 확인합니다.
2. 기능 구현·테스트·문서를 함께 갱신합니다.
3. PR에는 관련 Issue와 테스트 결과를 기록합니다.
4. 모든 팀원이 리뷰할 수 있으며, 승인 리뷰 1개 이상을 받은 뒤 병합합니다.
5. 일일 작업 내용은 `WMS 팀 일일 리포트` Discussion에 작성합니다.

## PR·충돌 최소화 규칙

- 하나의 Issue당 하나의 기능 브랜치만 사용합니다.
- 브랜치 예시: `feat/2-inbound-receiving`, `feat/29-location-movement`
- 담당 파트의 도메인 코드와 테스트를 우선 수정하고, 다른 파트 파일은 임의로 함께 수정하지 않습니다.
- 공통 DTO·예외·보안·설정·DB 마이그레이션 변경은 `파트-공통`으로 표시하고 PR 전에 팀에 공유합니다.
- API 계약과 엔터티 변경은 먼저 Issue 본문과 문서에 반영한 뒤 구현합니다.
- PR 하나에는 하나의 기능 목적만 담고, 대규모 포맷 변경과 기능 변경을 섞지 않습니다.
- PR 생성 전 대상 브랜치의 최신 변경을 반영하고 테스트를 실행합니다.
- 충돌이 발생하면 담당 파트끼리 해결하며, 다른 파트의 도메인 로직을 임의로 덮어쓰지 않습니다.
- `main`에는 직접 푸시하지 않고 PR을 통해 병합합니다.
