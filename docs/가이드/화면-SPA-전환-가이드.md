# 화면 SPA(React) 전환 가이드

mustache(서버 렌더링) 화면을 React SPA로 바꾸면 무엇이 달라지는지, 처음 보는 사람도 이해할 수 있도록 개념부터 실행 방법까지 정리한다.

> **상태: 확정(2026-12-14), 업무 화면 이전 완료.** 화면은 React SPA다([설계 결정 기록](../프로젝트/설계-결정-기록.md)). 서버의 mustache 템플릿 제거(#96)는 남아 있다. 아래의 비교 설명은 전환 배경을 이해하기 위한 것이다.
>
> 관련 Issue: #93(문서), #94(CORS 도입), #95(프론트 CI·배포), #96(전환 후 제거 체크리스트), #122(프론트 골격)

## 실행 요약

PowerShell 기준이며 저장소 루트에서 시작한다. 처음 설치와 자세한 설명은 [5장](#5-실행-방법)을 본다.

**React 화면만 볼 때** (백엔드 없이 열린다)

```powershell
cd frontend
```

```powershell
npm install
```

```powershell
npm run dev
```

터미널의 `Local:` 주소(`http://localhost:5173`)를 연다.

**백엔드(mustache 화면·API)를 실행할 때**

처음이라면 `.env`와 `JWT_SECRET` 설정이 먼저 필요하다([로컬 개발 환경](로컬-개발-환경.md)). 백엔드 테스트에도 `JWT_SECRET`이 필요하다.

```powershell
docker compose up -d mysql
```

그다음 IntelliJ에서 `local` 프로필로 앱을 실행하고 `http://localhost:8080`에 접속한다.

| 할 일 | 명령·주소 |
|---|---|
| 프론트 검사와 빌드 | `frontend`에서 `npm run lint`, `npm run build` |
| 빌드 결과 확인 | `frontend`에서 `npm run preview` 후 `/Food-Logistics-Inventory/` 주소 |
| 백엔드 테스트 | `.\gradlew.bat test` |
| 백엔드 상태 확인 | `http://localhost:8080/api/health` |
| 배포 | `main`에 머지하면 CI가 화면을 GitHub Pages에 올린다 |

## 1. 한눈에 보기

- 전환 전에는 **서버(Spring)가 HTML 화면을 완성해서** 브라우저에 보냈다(mustache).
- 전환하면 서버는 **JSON 데이터만** 주고, **브라우저에서 React가 화면을 그린다**.
- `/api`(백엔드)는 거의 그대로다. 바뀌는 것은 화면 파일, 화면 컨트롤러, 보안 설정의 일부, CORS, Docker·CI다.
- 개발 중에는 서버가 둘이다. 백엔드(`localhost:8080`)와 프론트 개발 서버(`localhost:5173`). 출처가 달라지므로 **CORS 설정이 필요**하다.

## 2. 처음 보는 사람을 위한 개념

### 2.1 웹 화면은 누가 만드는가

웹 서비스는 크게 두 곳이 일한다.

| 역할 | 하는 일 | 이 프로젝트에서 |
|---|---|---|
| 브라우저 | 사용자 눈에 보이는 화면을 그리고, 클릭·입력을 받는다 | Chrome, Edge 등 |
| 서버 | 데이터를 저장·계산하고, 규칙(재고 수량, 권한)을 지킨다 | Spring Boot 앱 |

"화면을 누가 완성하느냐"가 mustache와 React의 차이다.

### 2.2 mustache 방식 (서버 렌더링)

서버가 데이터를 템플릿에 끼워 **완성된 HTML**을 만들어 보낸다. 브라우저는 받은 HTML을 보여 준다.

```mermaid
sequenceDiagram
    participant B as 브라우저
    participant S as Spring 서버
    B->>S: 화면 주소 요청 (/outbound)
    S->>S: 템플릿에 데이터를 넣어 HTML 완성
    S-->>B: 완성된 HTML
    B->>S: 데이터 요청 (/api/...)
    S-->>B: JSON
```

이 프로젝트의 현재 방식은 "틀만 서버가 보내고, 데이터는 화면의 JS가 `/api`로 가져온다"이다([기술 스택](../설계/기술-스택.md)).

### 2.3 SPA(React) 방식

SPA는 Single Page Application의 약자다. 처음에 **빈 틀 하나와 JS 파일**만 받고, 이후 화면 이동은 브라우저 안에서 JS가 처리한다. 서버는 JSON만 응답한다.

```mermaid
sequenceDiagram
    participant B as 브라우저
    participant F as 프론트 파일 (index.html + JS)
    participant S as Spring 서버 (/api)
    B->>F: 처음 한 번 요청
    F-->>B: 빈 틀 + React JS
    B->>B: React가 화면을 그림
    B->>S: 데이터 요청 (/api/...)
    S-->>B: JSON
    B->>B: 받은 데이터로 화면 갱신
```

화면 이동(출고 → 재고)은 서버에 새 HTML을 요청하지 않고, 브라우저에서 필요한 부분만 바꾼다.

### 2.4 React에서 처음 만나는 용어

| 용어 | 뜻 | 비유 |
|---|---|---|
| 컴포넌트 | 화면의 한 조각(버튼, 표, 입력칸)을 만드는 함수 | 레고 블록 |
| props | 부모가 컴포넌트에 넘겨 주는 값 | 블록에 넘기는 설정 |
| state | 컴포넌트가 기억하는 값. 바뀌면 화면이 다시 그려진다 | 입력칸에 쓴 글자 |
| 라우터 | 주소(`/outbound`)에 따라 보여 줄 화면을 고른다 | 안내 표지판 |
| 빌드 | 개발용 코드를 브라우저가 읽는 파일(HTML·JS·CSS)로 묶는 작업 | 포장 |
| 개발 서버 | 코드를 고치면 바로 화면에 반영해 주는 임시 서버 | 미리보기 |
| Vite | 개발 서버와 빌드를 맡는 도구. 프로젝트 뼈대를 만들고 `npm run dev`·`npm run build`를 제공한다. 직접 쓰는 코드는 설정 파일 `vite.config.js` 몇 줄(API 프록시, 빌드 출력 경로)뿐이다 | 작업장과 포장 기계 |
| TanStack Query | 서버에서 데이터를 가져오는 일(로딩·에러 상태, 캐시, 변경 후 갱신)을 돕는 라이브러리. 화면마다 호출 코드(`useQuery`, `useMutation`)를 직접 써야 하고, 필수는 아니다 | 배달 주문 관리 도우미 |

### 2.5 출처(origin)와 CORS

**출처**는 `스킴(http) + 호스트(localhost) + 포트(5173)` 세 가지를 합친 값이다. 하나라도 다르면 다른 출처다.

| 주소 | 같은 출처? |
|---|---|
| `http://localhost:8080` 화면에서 `http://localhost:8080/api` 호출 | 같음 (지금 방식) |
| `http://localhost:5173` 화면에서 `http://localhost:8080/api` 호출 | 다름 (포트가 다르다) |
| `http://localhost:5173` 과 `http://127.0.0.1:5173` | 다름 (호스트가 다르다) |

핵심은 다음과 같다(수업 교재 14장).

- 다른 출처의 응답을 JS가 읽는 것을 **브라우저가 기본으로 막는다.** 서버는 응답을 보냈는데도 화면에서는 `Failed to fetch`가 나온다.
- 서버가 "이 출처는 허락한다"는 **허용 헤더**를 응답에 붙이면 브라우저가 응답을 넘겨준다. 이 설정이 **CORS 설정**이다.
- 막는 쪽은 서버가 아니라 브라우저다. 그래서 curl이나 Swagger가 아닌 핸디 스캐너·모바일 앱은 CORS 검사를 받지 않는다.
- JSON 본문이나 `Authorization` 헤더가 있는 요청은 브라우저가 먼저 **사전 요청(OPTIONS)**으로 "이 요청을 보내도 되나요?"를 묻는다. 이 사전 요청에는 토큰이 없으므로, 인증 검사보다 **앞에서** CORS 필터가 응답해야 한다.
- 로그인 응답의 `Authorization`, `Refresh-Token` 헤더를 JS가 읽으려면 서버가 **노출 헤더**로 따로 허용해야 한다.

예시 (사전 요청과 응답, 개념 설명용):

```text
요청   OPTIONS /api/outbound-orders
       Origin: http://localhost:5173
       Access-Control-Request-Method: POST
       Access-Control-Request-Headers: authorization,content-type

응답   200
       Access-Control-Allow-Origin: http://localhost:5173
       Access-Control-Allow-Methods: GET,POST,PATCH,DELETE,PUT
       Access-Control-Allow-Headers: Authorization,Content-Type
```

### 2.6 로그인 토큰과 재발급 흐름

인증 방식(JWT)은 전환해도 바뀌지 않는다([API 명세](../설계/API-명세.md) 인증 절). 달라지는 것은 **React 쪽에서 토큰을 어떻게 다루느냐**다.

| 항목 | 내용 |
|---|---|
| 로그인 | `POST /api/auth/login` → 응답 헤더 `Authorization`(access), `Refresh-Token`(refresh) |
| 요청마다 | `Authorization: Bearer <access 토큰>` 헤더를 붙인다 |
| 만료 | `401 ACCESS_TOKEN_EXPIRED`를 받으면 `/api/auth/refresh`로 새 토큰을 받고, 같은 요청을 다시 보낸다 |
| 로그인 필요 | `401`(`UNAUTHORIZED`)이나 `REFRESH_TOKEN_INVALID`이면 로그인 화면으로 보낸다 |
| 보관 | `localStorage`. 모든 탭·창이 함께 쓰고 30분 동안 조작이 없으면 로그아웃한다. XSS에 약하다는 한계가 있다 |

이 재발급 처리를 **API 호출 코드 한 곳**에 모아 두면, 화면마다 따로 구현하지 않아도 된다(예시):

```text
API 호출 함수(요청):
  1. 저장된 access 토큰을 Authorization 헤더에 붙여 보낸다
  2. 응답이 401 ACCESS_TOKEN_EXPIRED 이면
       /api/auth/refresh 로 새 토큰을 받아 저장하고, 같은 요청을 한 번만 다시 보낸다
  3. 재발급도 실패하면 토큰을 지우고 로그인 화면으로 이동한다
```

## 3. mustache와 React 비교

| 항목 | mustache (전환 전) | React SPA (지금) |
|---|---|---|
| 화면을 만드는 곳 | 서버 | 브라우저 |
| 서버가 주는 것 | HTML(틀) + JSON | 정적 파일(HTML·JS·CSS) + JSON |
| 화면 이동 | 주소마다 서버에 요청 | 브라우저 안에서 교체 |
| 필요한 도구 | Java·Gradle | Java·Gradle + **Node.js** |
| 화면 코드 위치 | `templates/<영역>/*.mustache`, `static/js` | 프론트 프로젝트 폴더(예: `frontend/`) |
| 화면 컨트롤러 | 영역별 `*PageController` 필요 | 필요 없음 |
| 빌드 | Gradle만 | 프론트 빌드 + Gradle |
| 개발 중 서버 | 1개(8080) | 2개(8080, 5173) → CORS 필요 |
| 오류 화면 | 서버의 `error/` 템플릿 | 프론트가 직접 처리 |
| 복잡한 화면(표·실시간 갱신) | 직접 JS를 많이 써야 한다 | 컴포넌트로 나눠 만들기 쉽다 |
| 학습 비용 | 낮다 | React·JS 도구 학습이 필요하다 |

## 4. 이 프로젝트에서 달라지는 것

### 4.1 바뀌는 것

| 영역 | 지금 | 전환 후 | 관련 Issue |
|---|---|---|---|
| 화면 파일 | `templates/` 13개와 `static/css·js` | 프론트 프로젝트로 이전 | #96 |
| 화면 컨트롤러 | `PageController` + 영역별 6개 | 제거 | #96 |
| 의존성 | `spring-boot-starter-mustache` | 제거 | #96 |
| 보안 경로 규칙 | 화면 경로를 인증 없이 허용 | 백엔드가 React 파일을 내려주지 않으므로 화면 경로 규칙을 제거 | #96, #66 |
| CORS | 필요 없음(같은 출처) | 개발 중 필요. 허용 출처는 환경 변수로 받는다 | #94 |
| 오류 응답 | 화면 주소 실패 시 HTML 오류 페이지 | `/api`는 JSON 그대로. 화면 오류는 프론트가 처리 | #96 |
| 토큰 처리 | 화면 JS가 헤더에 토큰을 실음 | React API 호출 코드 한 곳에서 부착·재발급 | #66과 협의 |
| Docker·CI | 백엔드 빌드만 | CI에 프론트 검사·빌드와 Pages 배포 추가. Docker는 그대로 | #95 |
| 로컬 개발 | 서버 1개 실행 | 백엔드 + 프론트 개발 서버 | 5장 |
| 테스트 | 백엔드 테스트 | 프론트 테스트 추가, 화면 오류 페이지 관련 백엔드 테스트 영향 확인 | #96 |
| 문서 | mustache 기준 | 기술 스택·API 명세·코드 컨벤션 갱신 | #93 |

### 4.2 바뀌지 않는 것

- `/api` 엔드포인트, 요청·응답 형식(`ApiResponse`, `ErrorResponse`, `PageResponse`), 에러 코드
- JWT 방식(access + 서버 저장 refresh), 권한 검사, 조직 범위 규칙
- 업무 규칙(FEFO, 만료 LOT 제외, 중복 할당 방지, 거래 이력)과 DB 구조
- Swagger UI(`local` 프로필) 사용 방법

## 5. 실행 방법

### 5.1 서버의 mustache 화면 실행

제거 전까지 남아 있는 mustache 화면은 백엔드를 실행하면 함께 열린다. 자세한 절차는 [로컬 개발 환경](로컬-개발-환경.md)을 본다.

```powershell
docker compose up -d mysql
```

그다음 IntelliJ에서 `local` 프로필로 앱을 실행하고 `http://localhost:8080`으로 접속한다.

### 5.2 프론트와 백엔드를 함께 실행

터미널은 세 개를 쓴다. 각 단계의 순서를 지킨다.

**미리 설치할 것**

| 도구 | 확인 명령 | 비고 |
|---|---|---|
| JDK 21 | `java -version` | 지금과 같다 |
| Docker Desktop | `docker version` | 지금과 같다 |
| Node.js 24 | `node -v`, `npm -v` | 버전은 `frontend/.nvmrc`에 고정했다. 설치 후 터미널을 다시 연다 |

**1단계: MySQL 실행**

```powershell
docker compose up -d mysql
```

**2단계: 백엔드 실행**

IntelliJ에서 `local` 프로필로 실행하고, 실행 구성의 **환경 변수**에 화면 출처를 허용한다(#94). `local` 프로필은 값을 넣지 않아도 `http://localhost:5173`을 허용한다.

```text
CORS_ALLOWED_ORIGINS=http://localhost:5173
```

환경 변수는 앱이 시작할 때 한 번만 읽으므로, 값을 바꾸면 백엔드를 다시 시작해야 한다. 백엔드가 정상인지 확인한다.

```text
http://localhost:8080/api/health
```

**3단계: 프론트엔드 개발 서버 실행**

```powershell
cd frontend
```

처음 한 번, 그리고 의존성이 바뀐 뒤에는 설치한다.

```powershell
npm install
```

개발 서버를 실행한다.

```powershell
npm run dev
```

터미널에 `Local: http://localhost:5173/`이 보이면 브라우저로 연다. **`127.0.0.1`이 아니라 `localhost`로 열어야 한다.** 허용 출처에 적은 값과 주소가 한 글자도 달라서는 안 된다.

**4단계: 동작 확인**

로그인과 API 연결을 확인하는 항목은 아래와 같다.

1. 로그인 화면에서 로그인한다.
2. 브라우저 개발자 도구(F12)의 Network 탭에서 `/api/...` 요청이 200인지 본다.
3. Console 탭에 `blocked by CORS policy`가 없어야 한다.

**종료**: 프론트·백엔드 터미널에서 `Ctrl + C`, MySQL은 `docker compose stop mysql`.

> 참고: 프론트 개발 서버의 프록시 기능으로 `/api`를 `localhost:8080`에 대신 전달하면 개발 중 CORS 없이도 같은 출처처럼 개발할 수 있다. 이 프로젝트는 프록시를 쓰지 않고 CORS 설정(#94)을 쓴다.

### 5.3 CORS 값을 넣는 곳

| 실행 방식 | 넣는 곳 | 값 예시 |
|---|---|---|
| IntelliJ(`local`) | 실행 구성의 환경 변수 | `CORS_ALLOWED_ORIGINS=http://localhost:5173` |
| Docker Compose | `.env`(저장소에 커밋하지 않음)와 `docker-compose.yml`의 `environment` | 같은 변수 이름 |
| AWS 운영 | GitHub Secrets·서버 환경 변수 | 운영 화면 주소 하나만 (여러 개는 쉼표) |

운영에는 기본값을 두지 않는다. 값이 없을 때 임의의 출처를 허용하는 동작이 되어서는 안 된다.

### 5.4 빌드와 배포

프론트를 빌드하면 배포용 파일이 만들어진다(Vite 기준 `dist/` 폴더).

```powershell
npm run build
```

React 화면은 백엔드 jar나 컨테이너에 넣지 않고 GitHub Pages로 따로 배포한다(#95). 백엔드의 Docker 실행 방법은 그대로다.

| 대상 | 배포 위치 | 배포 시점 |
|---|---|---|
| React 화면 | GitHub Pages | `main`에 머지하면 CI의 `pages` job |
| 백엔드 API | EC2의 Docker 컨테이너 | [AWS 배포](AWS-배포.md)의 `deploy` job |

화면과 API의 출처가 다르므로 운영에서도 CORS 설정이 필요하다. 설정 방법과 API 연결 전에 할 일은 [React 개발 가이드](React-개발-가이드.md) 7절을 본다.

### 5.5 테스트 실행

```powershell
.\gradlew.bat test
```

백엔드 테스트는 H2 메모리 DB로 돌아가므로 MySQL이 필요 없다. 프론트는 `frontend` 폴더에서 단위 테스트(`npm test`), 검사(`npm run lint`), 빌드로 확인한다.

```powershell
npm run lint
```

```powershell
npm run build
```

### 5.6 문제가 생겼을 때

| 증상 | 가능한 원인 | 해결 |
|---|---|---|
| 화면에 `Failed to fetch`, 콘솔에 `blocked by CORS policy` | 허용 출처와 접속 주소가 다르다(`127.0.0.1`, 포트 등) | 허용 출처 값과 주소를 한 글자씩 맞추고 백엔드를 다시 시작한다 |
| 로그인은 되는데 토큰이 비어 있음 | 노출 헤더(`Authorization`, `Refresh-Token`) 설정이 없다 | 노출 헤더에 두 헤더를 추가한다(교재 14장) |
| 사전 요청(OPTIONS)이 401 | 인증 필터가 CORS보다 먼저 동작한다 | `CorsFilter`가 인증 필터보다 앞에 있는지 확인한다 |
| `403 CORS_REJECTED` | 허용되지 않은 출처로 호출했다 | 허용 출처 환경 변수를 확인한다 |
| 환경 변수를 바꿨는데 그대로 | 값은 시작할 때 한 번만 읽는다 | 백엔드를 다시 시작한다 |
| 배포한 화면에서 새로 고침하면 GitHub 404 화면 | `404.html`이 올라가지 않았다 | CI의 `404.html 만들기` 단계를 확인한다(#95) |
| `401 ACCESS_TOKEN_EXPIRED`가 반복 | 재발급 처리가 없거나 재시도가 루프를 돈다 | 재발급은 실패 시 한 번만 재시도하고, 그래도 실패하면 로그인으로 보낸다 |
| `npm`을 찾을 수 없음 | Node.js 미설치 또는 터미널을 다시 열지 않았다 | 설치 후 터미널을 닫고 새로 연다 |
| 5173 포트를 이미 사용 중 | 다른 프로세스가 사용 중이다 | 프론트가 다른 포트로 뜨면 허용 출처도 그 포트로 바꾼다 |
| mustache 화면과 React 화면이 섞여 보임 | 서버 주소와 React 주소를 함께 열었다 | 업무 화면은 React 주소를 쓴다. mustache 템플릿은 #96에서 제거한다 |

## 6. 전환 순서

1. 결정 기록(완료): [설계 결정 기록](../프로젝트/설계-결정-기록.md)에 전환을 확정했다. (#93)
2. 방식 결정(완료): GitHub Pages로 따로 배포, 코드는 `frontend/`, Node 24. (#95)
3. 프론트 골격: 라우터, API 호출 코드(토큰·재발급), 공통 레이아웃, 로그인 화면.
4. 백엔드 준비: CORS 설정과 Docker·CI. (#94, #95)
5. 화면 이전: 각 파트가 자기 영역 화면을 React로 옮긴다. 전환 기간에는 mustache와 함께 둔다.
6. 제거: 파트별 mustache 화면을 지우고, 마지막에 공통 코드와 의존성을 지운다. (#96)
7. 문서·일정 정리: 합의된 방식으로 기술 스택, API 명세, 개발 일정을 갱신한다.

## 7. 정한 것과 남은 일

| 항목 | 결정 |
|---|---|
| 전환 여부 | React SPA로 전환한다(2026-12-14) |
| 배포 | GitHub Pages로 별도 배포 |
| 기술 구성 | Vite + React + JavaScript + React Router. UI 라이브러리는 화면을 만들 때 정한다 |
| 코드 위치·Node | `frontend/`, Node 24 |
| 토큰 보관 | `localStorage`(2026-12-30 `sessionStorage`에서 변경). XSS에 약하다는 한계가 있다 |
| 개발 중 프록시 | 쓰지 않는다. CORS 설정을 쓴다 |
| TanStack Query | 지금은 도입하지 않는다. 호출 코드가 반복되면 검토한다 |
| 담당 | 각 파트가 자기 화면, 공통 API 호출 코드와 로그인은 C |

| 기간 | 할 일 |
|---|---|
| ~12/18 | #95 PR 머지, 공통 API 호출 코드와 로그인 |
| ~12/24 | 파트별 핵심 화면(입고·재고·출고 우선) |
| ~12/28 | 반품·구독 화면, 통합 테스트 |

- **발표 시연:** 로컬에서 한다. GitHub Pages 화면은 지금의 HTTP API를 호출할 수 없다. Pages로 시연하려면 API 서버에 HTTPS를 붙이는 작업이 필요하다.
- **토큰 만료:** 재발급 API(`/api/auth/refresh`)가 구현되기 전까지는 만료되면 다시 로그인한다.

## 8. 용어 사전

| 용어 | 뜻 |
|---|---|
| 서버 렌더링 | 서버가 HTML을 완성해서 보내는 방식(mustache) |
| SPA | 한 번 받은 화면 틀 안에서 JS가 화면을 바꾸는 방식 |
| React | 화면을 컴포넌트로 만드는 JS 라이브러리 |
| 출처(origin) | 스킴·호스트·포트의 조합 |
| CORS | 다른 출처의 응답을 브라우저가 JS에 넘겨줄지 정하는 규칙 |
| 사전 요청(preflight) | 실제 요청 전에 브라우저가 `OPTIONS`로 허락을 묻는 요청 |
| 노출 헤더 | JS가 읽을 수 있도록 서버가 허용한 응답 헤더 |
| JWT | 서명된 토큰. 이 프로젝트의 access 토큰 |
| refresh 토큰 | access 토큰이 만료되었을 때 새로 받기 위한 서버 저장 토큰 |
| 빌드 | 개발용 코드를 배포용 파일로 묶는 작업 |
| 개발 서버 | 코드를 고치면 바로 반영해 주는 임시 서버 |
| 프록시 | 요청을 다른 서버에 대신 전달하는 중계 |
| 정적 파일 | 서버가 가공하지 않고 그대로 내려주는 파일(HTML·JS·CSS·이미지) |

## 9. 참고

- 수업 교재(REST API): 14장 CORS, 19장 리프레시 토큰, 20장 보안 점검, 21장 환경 변수·비밀값
- [기술 스택](../설계/기술-스택.md), [API 명세](../설계/API-명세.md), [코드 컨벤션](../설계/코드-컨벤션.md), [로컬 개발 환경](로컬-개발-환경.md), [설계 결정 기록](../프로젝트/설계-결정-기록.md)
- Issue: #93, #94, #95, #96
