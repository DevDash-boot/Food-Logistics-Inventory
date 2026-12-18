# React 개발 가이드 — 사용 방법과 주의사항

`frontend/`의 React 화면을 실행하고 고치는 방법, 작업할 때 지킬 점을 정리한다. SPA의 개념과 전환 배경은 [화면 SPA 전환 가이드](화면-SPA-전환-가이드.md), DB와 백엔드 실행은 [로컬 개발 환경](로컬-개발-환경.md)을 본다.

> 지금 React 화면에는 **로그인, 공통 틀(header·footer), 출고관리 화면**이 있다. 출고관리는 출고 요청·FEFO 할당·피킹·출고 검수·출고 확정 목록, 출고 요청 등록, 상세(할당부터 출고 확정까지)로 되어 있다. 나머지 업무 화면은 옮기기 전까지 mustache를 쓴다.

## 1. 구성

| 도구 | 역할 |
|---|---|
| Node.js 24 | 실행 환경. 버전은 `frontend/.nvmrc` |
| Vite | 개발 서버와 빌드 |
| React 19 (JavaScript) | 화면 |
| React Router 8 (`react-router`) | 주소에 따라 화면 전환 |
| three.js (`three`) | 메인 3D 화면 |

```text
frontend/
  index.html
  vite.config.js
  public/            그대로 복사되는 파일(favicon)
  src/
    main.jsx         시작점. BrowserRouter와 AuthProvider로 앱을 감싼다
    App.jsx          주소와 화면 연결. 로그인해야 볼 화면은 RequireAuth 안에 둔다
    index.css        공통 스타일(색·간격 변수)
    api/             API 호출(client.js), 로그인(auth.js), 토큰 보관(session.js)
    auth/            로그인 상태(AuthProvider, useAuth), 로그인 필요 화면 보호(RequireAuth)
    components/      공통 컴포넌트(ErrorBoundary)
    layouts/         공통 틀(상단 제목, 로그인한 사용자와 로그아웃)
    pages/           화면(로그인, 첫 화면, 접근 권한 없음, 없는 주소)
```

### 폴더와 파일별 역할

| 폴더·파일 | 역할 | 수정 |
|---|---|---|
| `main.jsx` | 시작점. 라우터와 로그인 상태(`AuthProvider`)로 앱을 감싼다 | 공통(팀에 알림) |
| `App.jsx` | 주소와 화면을 잇는 표. 새 화면의 라우트를 여기에 한 줄 추가한다 | 공통(팀에 알림) |
| `index.css` | 공통 스타일과 색·간격 변수 | 공통(팀에 알림) |
| `layouts/Layout.jsx` | 모든 화면에 보이는 틀. `Header`와 `Footer`를 배치한다 | 공통(팀에 알림) |
| `layouts/Header.jsx`, `Footer.jsx` | 상단 메뉴·사용자 이름·로그아웃, 하단 표시. 새 메뉴는 `Header.jsx`의 `MENUS`에 추가한다 | 공통(팀에 알림) |
| `api/client.js` | 모든 API 호출의 통로. 토큰 붙이기, 응답·오류 처리, 401 처리 | 공통(C) |
| `api/auth.js` | 로그인 요청과 내 정보 조회 | 공통(C) |
| `api/session.js` | 토큰과 사용자를 `sessionStorage`에 저장·삭제 | 공통(C) |
| `auth/AuthProvider.jsx`, `authContext.js` | 로그인한 사용자를 앱 전체에 공유 | 공통(C) |
| `auth/useAuth.js` | 화면에서 로그인 정보를 꺼내는 훅 | 공통(C) |
| `auth/RequireAuth.jsx` | 로그인하지 않았으면 로그인 화면으로 보낸다 | 공통(C) |
| `auth/roleLabels.js` | 권한 코드(`ORG_ADMIN` 등)를 화면용 이름으로 바꾼다 | 공통(C) |
| `components/ErrorBoundary.jsx` | 화면을 그리다 난 오류를 잡아 안내를 보여 준다 | 공통(C) |
| `pages/LoginPage.jsx` 등 | 로그인, 첫 화면, 접근 권한 없음, 없는 주소 화면 | 공통(C) |

### 파트별로 작업하는 곳

공통 파일은 건드리지 않고 아래 자기 위치에 파일을 추가한다. 하위 폴더 이름은 mustache `templates/`의 영역 이름과 맞춘다.

| 파트 | 화면 (`pages/`) | API 호출 (`api/`) | 라우트 (`App.jsx`) |
|---|---|---|---|
| A 입고·사용자 | `pages/inbound/`, `pages/account/` | `api/inbound.js`, `api/users.js` | 입고·사용자 관리 주소 추가 |
| B 재고·창고 | `pages/inventory/` | `api/inventory.js` | 재고·창고 주소 추가 |
| C 출고·게시판 | `pages/outbound/`, `pages/board/` | `api/outbound.js`, `api/board.js` | 출고·게시판 주소 추가 |
| D 반품·품질·구독 | `pages/returnquality/`, `pages/subscription/` | `api/returns.js`, `api/subscription.js` | 반품·구독 주소 추가 |

- 여러 파트가 쓸 부품(버튼, 표, 페이지 이동 등)은 `components/`에 두되, 만들기 전에 팀에 알린다. 한 파트에서만 쓰는 부품은 자기 `pages/<영역>/` 안에 둔다.
- API 호출 함수는 `api/client.js`의 `get`·`post`를 써서 파트별 파일에 모은다. 예: `api/board.js`에 `fetchNotices()`.
- `App.jsx`는 모두가 고치는 파일이라 PR마다 충돌하기 쉽다. 라우트는 자기 영역끼리 모아서 한 덩어리로 추가한다.

### 로그인 버튼을 누르면 일어나는 일

```text
LoginPage → useAuth().signIn → api/auth.js(login) → api/client.js → 서버
                                    └ 토큰 저장(api/session.js) → AuthProvider가 user 갱신 → 첫 화면으로 이동
```

### 로그인과 API 호출 쓰는 법

- API는 `api/client.js`의 `get`, `post`, `patch`, `del`로 호출한다. 토큰이 자동으로 붙고, 성공하면 `data`를 돌려주며, 실패하면 `ApiError`(`status`, `code`, `message`, `errors`)를 던진다. 화면에서 `fetch`를 직접 쓰지 않는다.
- 로그인 사용자는 `useAuth()`로 꺼낸다(`user`, `isLoggedIn`, `signIn`, `logout`). `user`는 `{ id, loginId, name, organizationId, organizationName, roleCodes }`다.
- 로그인한 사람만 볼 화면은 `App.jsx`의 `<RequireAuth>` 안에 라우트를 추가한다. 로그인하지 않았거나 토큰이 만료(401)되면 로그인 화면으로 보내고, 로그인하면 원래 가려던 주소로 돌아온다.
- 토큰은 브라우저 `sessionStorage`에 보관한다. 새로 고침해도 유지되고 탭을 닫으면 사라진다.
- 개발 중 API 주소는 기본이 `http://localhost:8080`이다. 바꾸려면 `VITE_API_BASE_URL`을 준다. 배포 빌드는 값이 없으면 같은 출처를 쓴다.
- 권한이 없는 화면은 `/forbidden`으로 보낸다. 화면의 권한 검사는 편의 기능이고 실제 검사는 서버가 한다.

## 2. 실행 방법

처음 한 번은 Node 버전을 맞춘다. nvm-windows는 `.nvmrc`를 자동으로 읽지 않는다.

```powershell
nvm install 24.24.0
```

```powershell
nvm use 24.24.0
```

`frontend` 폴더에서 실행한다.

```powershell
npm install
```

```powershell
npm run dev
```

터미널의 `Local:` 주소를 연다. 종료는 `Ctrl + C`다.

| 명령 | 하는 일 |
|---|---|
| `npm run dev` | 개발 서버. 저장하면 화면이 바로 바뀐다 |
| `npm run lint` | 코드 검사 |
| `npm run build` | 배포용 파일을 `dist/`에 만든다 |
| `npm run preview` | 빌드 결과를 내 PC에서 확인한다 |
| `npm ci` | `package-lock.json` 그대로 다시 설치한다 |

## 3. 화면 추가·수정

### 새 화면 만들기

1. `src/pages/`에 화면 파일을 만든다(예: `OutboundPage.jsx`).
2. `App.jsx`에 그 주소의 라우트를 추가해 새 화면으로 연결한다.
3. 자기 담당 화면만 고친다. 공통 파일(`Layout.jsx`, `App.jsx`, `index.css`)은 충돌하기 쉬우므로 고치기 전에 팀에 알린다.

### 화면에서 지킬 점

- 앱 안의 이동은 `<a href>`가 아니라 `<Link>`·`<NavLink>`를 쓴다. `<a>`는 앱을 처음부터 다시 불러온다.
- 화면 값은 `state`로 바꾼다. DOM을 직접 고치지 않는다.
- 목록을 그릴 때는 항목마다 고유한 `key`를 준다.
- `state`의 배열·객체는 직접 바꾸지 말고 새 값을 만든다.
- UI 라이브러리와 색 테마는 아직 없다. 도입할 때는 팀에서 정한 뒤 `index.css` 한 곳에서 관리한다.
- 컴포넌트 파일에서는 컴포넌트만 `export`한다. 다른 값을 함께 내보내면 `lint`가 알려 주고 저장 즉시 반영이 끊길 수 있다.

### 3D 화면(three.js)

메인 화면(`/`)이 three.js를 쓴다. 업무용 3D 창고 화면은 두지 않고, 메인 화면이 그 역할을 한다.

**메인 화면(`/`)**

주소 `/`는 3D 물류센터 시연 화면(`src/pages/hub/`)이다. 로그인 전에는 상단 틀 없이 이 화면만 보이고 오른쪽 위 `로그인` 버튼으로 로그인한다. 로그인한 뒤에도 같은 화면이 메인이고 상단 메뉴가 함께 보인다. 로그인하지 않아도 열리는 화면이라 로그인 전에는 **서버 데이터를 쓰지 않고** 숫자와 작업 현황이 모두 샘플이다(`시연 화면 · 샘플 데이터` 표시). 로그인하면 30초마다 서버 값을 읽어 `실시간 데이터` 표시와 함께 바꾼다. 서버 값을 하나도 못 받으면 샘플로 되돌리고 안내를 띄운다.

| 화면 부분 | 로그인 후 쓰는 값 |
|---|---|
| 요약 카드 | 보관 위치 수(`/api/warehouses/{id}/locations`), 오늘 출고 예정·처리 중 출고(`/api/outbound-orders/summary`), 진행 중 입고(`/api/inbound-orders`) |
| 창고 현황 링 | 전체·냉동·냉장 사용률(`usedCapacity / capacity`, `storageType`별) |
| 입출고 차량, 트럭 | 진행 중인 입고·출고 주문 각 2건까지. 상태가 도착 중·작업 중 단계로 바뀐다 |
| 작업 현황 | 최근 입고·출고 주문 4건 |
| 장비(지게차, AGV, 작업자) | 연출이며 서버 값이 아니다 |

서버 값을 화면 값으로 바꾸는 코드는 `hubLive.js`에 있다. 재고 수량과 LOT 위치 API는 아직 없어 쓰지 않는다.

| 파일 | 역할 |
|---|---|
| `HubPage.jsx` | 요약 카드, 작업 현황, 창고 현황, 미니맵을 3D 위에 얹는다 |
| `hubScene.js` | 랙, 냉동·냉장 창고, 컨베이어, 지게차, AGV, 작업자가 정해진 경로로 움직이는 3D 장면. 앞쪽 바깥의 입고장·출고장에는 화물 트럭이 도착, 하차·상차, 출발을 반복한다 |
| `hubData.js` | 요약 숫자와 작업 현황 샘플 |
| `hubLive.js` | 서버 응답을 요약 카드, 링, 차량, 작업 현황 값으로 바꾼다 |
| `../../api/hub.js` | 메인 화면이 읽는 입고 목록 호출 |
| `hub.css` | 어두운 카드 스타일. 900px 미만에서는 장면 아래로 카드를 쌓는다 |

입출고 차량 목록과 작업 현황의 차량 소식은 장면 안 트럭의 단계와 같이 움직인다. `DOCK_BAYS`(`hubScene.js`)에서 차량 수와 위치를 바꾼다.

**three 설치**

3D를 쓰려고 `frontend/`에 `three` 패키지를 추가했다. 새로 받은 코드에서는 `npm ci`나 `npm install`만 하면 함께 설치된다. 처음부터 추가한다면 아래처럼 한다.

```powershell
cd frontend
npm install three
```

- `package.json`의 `dependencies`에 `three`가 들어가고 `package-lock.json`이 바뀐다. 둘 다 커밋한다.
- 마우스로 돌리는 `OrbitControls`는 `three/addons/controls/OrbitControls.js`에서 가져온다. 따로 설치하지 않는다.
- three는 크기가 커서 빌드할 때 500kB 넘는 묶음 경고가 뜬다. 오류는 아니다.

**고칠 때 주의**

- 3D 장면은 `hubScene.js`에서 만들고 React는 건드리지 않는다. 장면을 바꿀 때 `dispose`가 메모리를 정리하는지 함께 본다.
- 움직이는 표시는 `prefers-reduced-motion`을 켠 사람에게는 멈춘다.

## 4. API 연결 전에 알아야 할 것

### 주소와 CORS

개발 중에는 서버가 두 개다. 화면(`5173`)과 API(`8080`)의 출처가 달라 CORS 설정이 필요하다.

- `local` 프로필은 `http://localhost:5173`만 기본으로 허용한다.
- 다른 개발 서버가 5173을 쓰면 이 프로젝트는 `5174`로 뜨고 **API 호출이 `403 CORS_REJECTED`가 된다.** 5173을 비우고 다시 실행한다.
- `localhost`와 `127.0.0.1`은 다른 출처다.
- API 주소는 코드에 직접 쓰지 않고 환경 변수(`VITE_API_BASE_URL`)로 받는다. 비어 있으면 같은 출처를 쓰게 만든다.

### 환경 변수는 공개된다

`VITE_`로 시작하는 값은 빌드 결과에 그대로 들어가 누구나 볼 수 있다. 비밀번호, 비밀 키, 토큰을 넣지 않는다. 값을 바꾸면 개발 서버를 다시 시작한다.

### 응답 형식

- 성공: `{ data, message, timestamp }`. 실제 값은 `data`에 있다.
- 실패: `{ code, message, timestamp, errors }`. 분기는 `message`가 아니라 `code`로 한다.

### 로그인과 토큰

- 로그인(`POST /api/auth/login`) 응답의 `Authorization` 헤더에 access 토큰이 온다. 값에 `Bearer `가 이미 붙어 있으므로 **다시 붙이지 않고** 그대로 요청 헤더에 넣는다.
- access 토큰은 30분 뒤 만료되고 `401 ACCESS_TOKEN_EXPIRED`가 온다.
- **refresh 토큰 발급과 재발급 API는 아직 구현되어 있지 않다.** [API 명세](../설계/API-명세.md)에는 설계가 있다. 그 전까지 만료되면 다시 로그인하게 한다.
- 토큰 붙이기와 만료 처리는 화면마다 쓰지 말고 API 호출 코드 한 곳에 모은다.
- 화면에서 버튼을 숨기는 것은 편의 기능이다. 권한 검사는 서버가 한다.

## 5. 자주 막히는 상황

| 증상 | 확인할 것 |
|---|---|
| `npm run dev`가 Node 버전 오류로 실패 | `node -v`가 24인지 확인한다. IntelliJ는 완전히 껐다 켠다 |
| 설정이나 패키지를 바꾼 것이 반영되지 않는다 | `vite.config.js`를 바꾸거나 패키지를 설치했다면 개발 서버를 껐다 켠다 |
| 빈 화면 | 브라우저 F12의 Console 오류를 본다. 고친 뒤에도 같으면 서버를 다시 시작한다 |
| 다른 프로젝트 화면이 열린다 | 터미널의 `Local:` 주소를 확인한다 |
| `blocked by CORS policy` | 접속 주소와 허용 출처가 같은지 확인한다 |
| 배포 후 새로고침하면 GitHub 404 화면 | CI의 `404.html 만들기` 단계가 성공했는지 확인한다 |

포트를 쓰는 프로세스는 아래로 확인한다. 끄기 전에 어느 프로젝트의 서버인지 확인한다.

```powershell
Get-NetTCPConnection -State Listen -LocalPort 5173,5174 -ErrorAction SilentlyContinue
```

## 6. 커밋·PR 전에

- [ ] `npm run lint`와 `npm run build`가 통과한다
- [ ] `package.json`을 바꿨다면 `package-lock.json`도 함께 커밋한다
- [ ] `node_modules/`, `dist/`, `.env.local`은 커밋하지 않는다
- [ ] 화면을 브라우저에서 직접 확인했다(좁은 화면 포함)

`npm ci`는 `node_modules`를 지우고 다시 설치하므로 개발 서버를 끄고 실행한다. CI의 `frontend` 작업도 `npm ci`, `lint`, `build`를 실행한다.

## 7. 배포와 남은 일

### 배포

React 화면은 백엔드와 따로 GitHub Pages에 배포한다. 배포한 화면은 누구나 볼 수 있다.

- 주소: `https://devdash-boot.github.io/Food-Logistics-Inventory/`
- 시점: `main`에 머지하면 CI의 `pages` job이 배포한다. PR에서는 검사와 빌드만 한다.
- 처음 한 번: 저장소 `Settings → Pages → Source`를 `GitHub Actions`로 바꾼다. 바꾸지 않으면 `pages` job이 실패한다.

화면을 고칠 때 지킬 점은 다음과 같다.

- 빌드 결과는 저장소 이름 경로를 쓴다(`vite.config.js`의 `base`). `npm run preview`도 `/Food-Logistics-Inventory/`에서 열린다.
- `public/`의 파일을 코드에서 가리킬 때는 `/파일명`이 아니라 `import.meta.env.BASE_URL`을 붙인다.
- 새로 고침하면 화면은 보이지만 HTTP 상태 코드는 404다(`404.html` 복사본을 쓰기 때문).

### 남은 일

| 할 일 | 언제 | 내용 |
|---|---|---|
| API 서버에 HTTPS 적용 | API 연결 전 | Pages는 HTTPS라 지금의 HTTP API를 호출할 수 없다 |
| 운영 CORS 설정 | API 연결 전 | `CORS_ALLOWED_ORIGINS`에 `https://devdash-boot.github.io`(경로 없이)를 넣는다 |
| 파트별 화면에서 API 연결 | 파트별 화면 작업 시 | 로그인과 API 호출 코드는 이미 있다. 4절의 주의사항을 따른다 |
| 토큰 재발급 | refresh API 구현 후 | 지금은 만료되면 다시 로그인한다 |
| mustache 화면 제거 | 모든 화면을 옮긴 뒤 | #96. 그 전에는 지우지 않는다 |

## 참고

- [React 강의 노트](https://insertvalue2.github.io/lecture-react/): 17장(React Router), 22장(빌드와 배포)
- [화면 SPA 전환 가이드](화면-SPA-전환-가이드.md), [API 명세](../설계/API-명세.md), [로컬 개발 환경](로컬-개발-환경.md)
