# React 개발 가이드 — 사용 방법과 주의사항

`frontend/`의 React 화면을 실행하고 고치는 방법, 작업할 때 지킬 점을 정리한다. SPA의 개념과 전환 배경은 [화면 SPA 전환 가이드](화면-SPA-전환-가이드.md), DB와 백엔드 실행은 [로컬 개발 환경](로컬-개발-환경.md)을 본다.

> 업무 화면(대시보드, 입고·적치, 재고·창고, 출고, 반품·품질, 구독·결제, 게시판, 계정)은 React로 옮겼다. 서버의 mustache 템플릿은 제거 작업(#96) 전까지 저장소에 남아 있으며, 새 화면은 `frontend/`에 만든다.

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
    auth/            로그인 상태(AuthProvider, useAuth), 로그인 필요 화면 보호(RequireAuth), 권한별 화면 제한(RequireRole)
    components/      공통 컴포넌트(ErrorBoundary, PageState)
    layouts/         공통 틀(왼쪽 메뉴, 상단 줄, 메뉴 목록, 아이콘)
    pages/           화면. 업무별 하위 폴더와 로그인·접근 권한 없음·없는 주소 화면
```

### 폴더와 파일별 역할

| 폴더·파일 | 역할 | 수정 |
|---|---|---|
| `main.jsx` | 시작점. 라우터와 로그인 상태(`AuthProvider`)로 앱을 감싼다 | 공통(팀에 알림) |
| `App.jsx` | 주소와 화면을 잇는 표. 새 화면의 라우트를 여기에 한 줄 추가한다 | 공통(팀에 알림) |
| `index.css` | 공통 스타일과 색·간격 변수 | 공통(팀에 알림) |
| `layouts/Layout.jsx` | 모든 화면에 보이는 틀. `Sidebar`, `Header`, `Footer`를 배치하고 서랍 메뉴를 여닫는다 | 공통(팀에 알림) |
| `layouts/menus.js` | 주 메뉴 목록(`MENUS`). 새 메뉴는 자기 항목에 `to`와 `items`를 채운다. `roles`를 적으면 그 권한이 있는 사람에게만 보인다 | 공통(팀에 알림) |
| `layouts/Sidebar.jsx`, `Header.jsx`, `Footer.jsx` | 왼쪽 메뉴와 로그아웃, 상단 줄(메인 화면에서는 가로 메뉴), 하단 표시 | 공통(팀에 알림) |
| `layouts/Icon.jsx` | 메뉴에 쓰는 선 아이콘 | 공통(팀에 알림) |
| `api/client.js` | 모든 API 호출의 통로. 토큰 붙이기, 응답·오류 처리, 401 처리 | 공통(C) |
| `api/auth.js` | 로그인 요청과 내 정보 조회 | 공통(C) |
| `api/session.js` | 토큰과 사용자를 `localStorage`에 저장·삭제 | 공통(C) |
| `auth/AuthProvider.jsx`, `authContext.js` | 로그인한 사용자를 앱 전체에 공유 | 공통(C) |
| `auth/useAuth.js` | 화면에서 로그인 정보를 꺼내는 훅 | 공통(C) |
| `auth/RequireAuth.jsx` | 로그인하지 않았으면 로그인 화면으로 보낸다 | 공통(C) |
| `auth/RequireRole.jsx` | 정해진 권한이 없으면 접근 권한 없음 화면으로 보낸다 | 공통(C) |
| `auth/roles.js` | 화면에서 쓰는 권한 묶음과 `hasRole(user, roles)`. 기준은 서버의 `SecurityConfig` | 공통(C) |
| `auth/roleLabels.js` | 권한 코드(`ORG_ADMIN` 등)를 화면용 이름으로 바꾼다 | 공통(C) |
| `components/ErrorBoundary.jsx` | 화면을 그리다 난 오류를 잡아 안내를 보여 준다 | 공통(C) |
| `components/PageState.jsx` | 오류(`ErrorText`, `onRetry`를 주면 다시 시도 버튼), 불러오는 중(`Loading`), 빈 목록(`Empty`) 표시. 화면에서 따로 만들지 않고 이것을 쓴다 | 공통(C) |
| `pages/LoginPage.jsx` 등 | 로그인, 첫 화면, 접근 권한 없음, 없는 주소 화면 | 공통(C) |

### 파트별로 작업하는 곳

공통 파일은 건드리지 않고 아래 자기 위치에 파일을 추가한다. 하위 폴더 이름은 mustache `templates/`의 영역 이름과 맞춘다.

| 파트 | 화면 (`pages/`) | API 호출 (`api/`) | 라우트 (`App.jsx`) |
|---|---|---|---|
| A 입고·사용자 | `pages/inbound/`, `pages/account/` | `api/inbound.js`, `api/putaway.js`, `api/users.js`, `api/auth.js`, `api/audit.js` | 입고관리, 사용자 관리, 내 정보, 가입·로그인 |
| B 재고·창고 | `pages/inventory/` | `api/inventory.js` | 재고·창고 주소 추가 |
| C 출고·게시판 | `pages/outbound/`, `pages/board/` | `api/outbound.js`, `api/board.js` | 출고·게시판 주소 추가 |
| D 반품·품질·구독 | `pages/returnquality/`, `pages/subscription/` | `api/returns.js`, `api/subscription.js` | 반품·구독 주소 추가 |

- 여러 파트가 쓸 부품(버튼, 표, 페이지 이동 등)은 `components/`에 두되, 만들기 전에 팀에 알린다. 한 파트에서만 쓰는 부품은 자기 `pages/<영역>/` 안에 둔다.
- API 호출 함수는 `api/client.js`의 `get`·`post`를 써서 파트별 파일에 모은다. 예: `api/board.js`에 `fetchNotices()`.
- `App.jsx`는 모두가 고치는 파일이라 PR마다 충돌하기 쉽다. 라우트는 자기 영역끼리 모아서 한 덩어리로 추가한다.

### 입고·계정 화면 확인 (#140 파트 A)

| 화면 | React 주소 | 동작과 권한 |
|---|---|---|
| 가입·로그인 | `/signup`, `/login` | 새 조직과 첫 관리자 계정을 함께 생성한다. 가입 후 아이디만 로그인 화면에 전달한다. |
| 내 정보 | `/me` | 로그인한 사용자가 상단이나 사이드바의 이름을 눌러 조직과 역할을 확인한다. |
| 사용자 관리 | `/users`, `/users/new`, `/users/audit-logs` | 조직 관리자만 직원을 검색·생성하고 역할과 활성 상태를 변경한다. 마지막 활성 관리자 보호는 서버가 검사한다. 감사 로그는 대상 종류와 번호로 거른다. |
| 입고 요청 | `/inbound`, `/inbound/new`, `/inbound/:id` | 입고 번호로 상세를 연다. 입고 담당자와 관리자가 요청 등록·수정·취소 및 합격분 확정을 진행한다. |
| 입고 검수 | `/inbound/inspection`, `/inbound/inspection/:id` | 실제 도착을 확인한 입고 담당자 또는 관리자가 검수 대기 목록에서 검수 시작을 누른다. 검수 중 목록에서 검수 입력을 눌러 LOT별 판정을 저장한다. 도착하지 않은 품목은 `미도착`으로 표시하고, 잘못 시작한 검수는 입고 상세의 `검수 시작 취소`로 되돌린다. |
| 격리·반송 | `/inbound/quality-holds`, `/inbound/return-to-supplier` | 불합격 수량은 자동 격리된다. 입고 담당자와 관리자가 거래처 반송을 확정한다. 전량 반송한 건은 이력에서 확인한다. |
| 적치 | `/inbound/putaway`, `/inbound/putaway/:taskId` | 입고·재고 담당자와 관리자가 위치별 적치와 보류·재개를 처리한다. 입고 상세에서 이동하면 해당 입고 번호로 검색한다. |

입고·격리·적치 목록과 상세는 로그인한 조직 안에서 조회한다. 반송과 적치 요청에는 화면에서 확인한 처리 전 잔량을 보낸다. 다른 사용자가 먼저 처리했거나 결과를 받지 못했다면 최신 잔량과 이력을 확인한 뒤 다시 진행한다.

[A파트 수동 테스트](../테스트/수동/A-입고-사용자.md)에서 업무 순서와 검증 기준을 확인한다.

### 로그인 버튼을 누르면 일어나는 일

```text
LoginPage → useAuth().signIn → api/auth.js(login) → api/client.js → 서버
                                    └ 토큰 저장(api/session.js) → AuthProvider가 user 갱신 → 첫 화면으로 이동
```

### 로그인과 API 호출 쓰는 법

- API는 `api/client.js`의 `get`, `post`, `patch`, `del`로 호출한다. 토큰이 자동으로 붙고, 성공하면 `data`를 돌려주며, 실패하면 `ApiError`(`status`, `code`, `message`, `errors`)를 던진다. 화면에서 `fetch`를 직접 쓰지 않는다.
- 로그인 사용자는 `useAuth()`로 꺼낸다(`user`, `isLoggedIn`, `signIn`, `logout`). `user`는 `{ id, loginId, name, organizationId, organizationName, roleCodes }`다.
- 로그인한 사람만 볼 화면은 `App.jsx`의 `<RequireAuth>` 안에 라우트를 추가한다. 로그인하지 않았거나 토큰을 재발급할 수 없으면(401) 로그인 화면으로 보내고, 로그인하면 원래 가려던 주소로 돌아온다.
- 토큰은 브라우저 `localStorage`에 보관한다. 새로 고침하거나 새 탭·창을 열어도 로그인이 유지되고, 30분 동안 조작이 없으면 로그아웃된다.
- 개발 중 API 주소는 기본이 `http://localhost:8080`이다. 바꾸려면 `VITE_API_BASE_URL`을 준다. 배포 빌드는 값이 없으면 같은 출처를 쓴다.
- 권한이 필요한 화면은 `App.jsx`에서 `<RequireRole roles={...}>`로 감싼다. 권한이 없으면 `/forbidden`으로 보낸다. 화면의 권한 검사는 편의 기능이고 실제 검사는 서버가 한다.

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
| `npm test` | `test/`의 단위 테스트. CI에서도 실행한다 |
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
- UI 라이브러리는 쓰지 않는다. 색·간격·모서리는 `index.css`의 변수만 쓰고, 화면 CSS에 값을 직접 쓰지 않는다. 메인 화면에서만 쓰는 색은 `hub.css`에 따로 둔다.
- 기본색은 연한 하늘색이다. `--color-primary`는 버튼 같은 바탕에만 쓰고 글자는 `--color-on-primary`로 올린다. 흰 바탕의 하늘색 글자와 강조선은 `--color-primary-text`를 쓴다.
- 요약 카드는 `kpis`·`kpi`, 상태 배지는 `badge` 클래스를 쓴다. 색은 `data-tone`(`ok`, `warn`, `info`, 배지는 `error`도)으로 고르고, 없으면 기본색이다.
- 화면 폭은 1024px 이상, 1023px 이하(메뉴가 서랍으로 바뀜), 640px 이하 세 가지로 확인한다.
- 컴포넌트 파일에서는 컴포넌트만 `export`한다. 다른 값을 함께 내보내면 `lint`가 알려 주고 저장 즉시 반영이 끊길 수 있다.

### 3D 화면(three.js)

메인 화면(`/`)이 three.js를 쓴다. 업무용 3D 창고 화면은 두지 않고, 메인 화면이 그 역할을 한다.

**메인 화면(`/`)**

주소 `/`(`src/pages/hub/`)는 로그인 여부에 따라 다른 화면을 보여 준다. 로그인 전에는 물류센터 외관 사진을 배경으로 둔 소개 화면으로, 소개 문구와 `로그인` 버튼만 있고 서버를 부르지 않으며 숫자도 보여 주지 않는다. 로그인하면 같은 주소에서 상단 메뉴와 함께 메인 화면이 열리고 30초마다 서버 값을 읽는다. 읽기 전이거나 서버 값을 하나도 못 받으면 숫자를 `-`로 두고 안내를 띄운다. **샘플 숫자는 쓰지 않는다.** 로컬에서 `DEMO_DATA_ENABLED=true`로 띄운 서버는 시연용 데이터를 DB에 넣으므로 화면에도 그 값이 나온다.

| 화면 부분 | 로그인 후 쓰는 값 |
|---|---|
| 요약 카드 | 전체 재고(`/api/dashboard/stock-summary`), 오늘 출고(`/api/outbound-orders/performance`의 확정 건수와 수량), 오늘 입고(`/api/inventory/transactions`에서 오늘 적치한 수량, `/api/putaway-tasks`로 센 입고 건수), 처리 중 입출고(아래 단계별 건수의 합). 모두 30초마다 다시 읽는다 |
| 창고 현황 링 | 전체·냉동·냉장 사용률(`usedCapacity / capacity`, `storageType`별) |
| 입출고 차량, 트럭 | 진행 중인 입고·출고 주문 각 2건까지. 상태가 도착 중·작업 중 단계로 바뀐다 |
| 작업 현황 | 출고일(입고는 등록 시각)이 늦은 순으로 입고·출고 주문 4건. 출고 요청 목록과 같은 순서다 |
| 단계별 건수 | 입고는 `/api/inbound-orders`의 상태별 전체 건수, 출고는 `/api/outbound-orders/summary` |
| 지게차 `F-03`(피킹), `F-01`(적치) | 실제 피킹·적치 작업(`/api/picking-tasks`, `/api/putaway-tasks`, 10초마다). 다음 위치에서 `실적 대기`로 기다리다가 실적이 입력되면 옮긴다. 피킹 실적은 작업을 완료할 때 한 번에 반영되고, 적치 위치는 처리한 뒤에 정해진다. [3D 실적 연동 설계](../설계/3D-실적-연동.md) |
| 그 밖의 장비(지게차 `F-02`·`F-04`, AGV, 이동 로봇, 로봇 팔, 작업자) | 연출이며 서버 값이 아니다. 하차와 상차는 도크에 선 주문이 검수 중일 때만 한다 |
| 2D View 보관 칸 | 상온 보관 위치의 사용률. 코드 첫 글자가 랙 이름과 같으면 그 랙에, 아니면 빈칸에 차례로 놓는다. 실제 좌표가 아니다 |

화면은 `3D View`, `Top View`, `2D View` 세 가지다. `이동 경로`를 켜면 장비의 이번 동선이 번호와 함께 나오고 지나온 지점은 체크로 바뀐다. 트럭, 장비, 랙 칸, 냉동·냉장 창고, 검수대, 로봇 팔을 누르면 정보창이 열린다. 출고 차량과 피킹 중인 `F-03`의 정보창에서는 출고 상세로 이동한다. 실적을 따라가는 지게차의 정보창에는 상품, LOT, 유통기한, 수량, 위치가 나온다. 장비는 이름표가 아니라 모형을 눌러야 정보창이 열린다. 장비의 위치와 랙 칸·단은 화면에서 정한 자리다.

서버 값을 화면 값으로 바꾸는 코드는 `hubLive.js`에 있다. 보관 칸은 LOT 위치를 쓰지 않는다. LOT와 위치는 작업 중인 지게차의 이름표와 정보창에만 나온다.

| 파일 | 역할 |
|---|---|
| `HubPage.jsx` | 로그인 여부에 따라 아래 두 화면 중 하나를 고른다 |
| `HubIntro.jsx` | 로그인 전 소개 화면. 배경 사진은 `src/assets/center-exterior.webp`이고 3D 코드는 내려받지 않는다 |
| `HubLive.jsx` | 로그인 후 메인 화면. 서버 값을 읽어 요약 카드, 작업 현황, 창고 현황, 미니맵을 3D 위에 얹는다 |
| `HubInfo.jsx`, `hubInfo.js` | 고른 대상의 정보창과 그 안에 넣을 값 |
| `hubScene.js` | 3D 장면. 카메라, 조명, 이름표, 동선 번호, 눌러서 고르기를 맡고 움직임 값을 모델에 옮긴다 |
| `hubBackdrop.js` | 움직이지 않는 물체를 한 번만 그려 두고 카메라가 움직일 때만 다시 그린다 |
| `hubPlan.js` | 같은 움직임을 위에서 본 2D 평면도로 그린다 |
| `hubLayout.js` | 건물, 랙, 도크, 레일, 기둥의 위치. 3D와 2D, 움직임이 함께 쓴다 |
| `hubMotion.js`, `hubDrive.js` | 지게차·AGV의 작업 순서와 이동 계산. three.js를 쓰지 않는다 |
| `hubJobs.js` | 피킹·적치 작업을 읽어 기다릴 곳과 새 실적을 가려낸다 |
| `hubJobDrive.js`, `hubSpots.js` | 실적을 따라가는 지게차의 움직임과 위치 코드를 화면 자리로 바꾸는 규칙 |
| `hubCell.js` | 상자 적재 구역의 레일, 로봇 팔, 이동 로봇, 상자 나르는 작업자의 움직임 |
| `hubBuild.js`, `hubModels.js`, `hubProps.js` | 건물과 설비, 차량과 작업자, 적재 구역과 소품 모델 |
| `hubData.js` | 장비와 보관 칸의 색 설명 |
| `hubLive.js` | 서버 응답을 요약 카드, 링, 차량, 작업 현황 값으로 바꾼다 |
| `../../api/hub.js` | 메인 화면이 읽는 입고 목록, 재고 합계, 오늘 입고 건수와 수량, 적치 작업 호출 |
| `hub.css` | 하늘색 바탕과 흰 카드, 소개 화면 스타일. 900px 미만에서는 장면 아래로 카드를 쌓는다 |

`DOCK_BAYS`(`hubLayout.js`)에서 차량 위치를 바꾼다. 위치를 옮기면 레일(`BELT`)과 장비 통로(`LANES`)도 함께 맞춰야 장비가 물건을 지나지 않는다.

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
- 내장 그래픽에서도 끊기지 않게 그리는 양을 줄여 두었다. 그림자는 쓰지 않는다. 움직이지 않는 물체는 `mergeStatic`이 하나로 합치고, `hubBackdrop.js`가 화면의 두 배 크기로 한 번 그린 뒤 줄여 둔 그림을 다시 쓴다. 서 있는 트럭도 이 그림에 함께 그린다. 새로 움직이는 물체를 `mergeStatic`보다 먼저 만들면 `userData.moving = true`를 준다. 빠뜨리면 화면에서 멈춰 보인다.
- 브라우저의 그래픽 가속이 꺼져 있으면 3D를 CPU로 그려 매우 무겁다. 이때는 장비의 반사광을 빼고 초당 20장쯤으로 줄여 그린다. 화면을 돌리는 동안만 배경을 0.75배 크기로 그리고, 손을 떼면 감속 없이 멈춰 바로 선명한 그림으로 돌아간다. 크롬은 `chrome://settings/system`의 `가능한 경우 그래픽 가속 사용`을 켜면 된다.
- 로그인 화면의 배경(`src/assets/login-warehouse.webp`)은 이 3D 장면을 그려 저장한 이미지다.

**출고 건수의 기준**

3D 메인 화면, 출고 요청 화면, 대시보드는 같은 이름과 기준으로 센다. 기준은 `src/pages/outbound/status.js`의 `STAGE_STATUSES` 한 곳에만 둔다.

| 이름 | 상태 |
|---|---|
| 할당 대기 | `REQUESTED`, `WAITING_STOCK` |
| 피킹 | `ALLOCATED`, `PICKING` |
| 출고 검수 | `INSPECTING` |
| 처리 중 출고 | 위 세 단계의 합 |
| 처리 중 입출고 | 처리 중 출고에 입고 예정·입고 검수·적치 건수를 더한 값. 완료·취소·실패는 넣지 않는다. 메인 화면과 대시보드의 요약 카드에 쓴다 |
| 오늘 출고 | 오늘 출고 확정한 **주문(건)**. 상품 수량(개)은 옆에 작게 적는다. 대시보드의 단계별 현황도 같은 값을 크게 쓰고 지금까지 확정한 건수는 `누적`으로 작게 적는다. 출고 요청 화면의 상태 단추에 있는 출고 완료는 전체 기간 누적 건수다 |
| 오늘 입고 | 오늘 적치를 마친 **입고 요청(건)**. 수량과 누적 건수는 출고와 같은 방식으로 적는다. 일부만 적치한 요청은 건수에 넣지 않고 수량에만 넣는다 |
| 오늘 피킹 완료 | 오늘 피킹을 마친 작업(건). 아직 검수·확정을 기다리는 주문도 들어가므로 오늘 출고보다 많을 수 있다 |

**대시보드(`src/pages/dashboard/`)**

위에서부터 전체 요약, 입고·출고·재고·반품의 단계별 현황, 확인할 일, 차트, 구독과 게시판 순서다. 영역별 값은 `api/hub.js`가 읽고 단계 묶음은 `flow.js`에 있다. 한 영역을 읽지 못해도 나머지는 보여 준다.

| 영역 | 쓰는 값 |
|---|---|
| 입고, 출고 | 처리 중 단계는 지금 남은 건수, 마지막 칸은 요약 카드와 같은 오늘 건수다. 머리글의 처리 중은 앞 세 단계의 합이다 |
| 입고, 반품 | `/api/inbound-orders`, `/api/returns`를 상태마다 `size=1`로 읽은 전체 건수. 실패·취소·반려는 넣지 않는다 |
| 재고 | `/api/dashboard/stock-summary`. 만료 LOT는 가용에 넣지 않고 따로 센다 |
| 확인할 일 | 납기 지난 출고, 방치된 피킹·하루 넘은 부분 할당(`/api/outbound-orders/partial-allocations`)·덜 담아 실사할 재고(`/api/picking-tasks/short-stocks`, 셋 다 출고 담당자와 조직 관리자에게만 보인다), 입고 격리(`/api/inbound-orders/quality-holds`), 만료 재고, 폐기 승인 대기(`/api/inventory/disposal-requests`), 인수인계 |
| 구독·결제 | `/api/subscriptions/current`, `/api/subscription-plans` |

**대시보드 차트**

차트 라이브러리 없이 SVG와 CSS로 그린다. `charts.jsx`가 차트 모양, `chartData.js`가 서버 응답 변환, `DashboardCharts.jsx`가 조회와 배치를 맡는다.

| 차트 | 쓰는 값 |
|---|---|
| 처리 중인 출고 | `/api/outbound-orders/summary` |
| 온도대별 보관 사용률 | `/api/warehouses/{id}/locations` |
| 일별 입고 수량 | `/api/inventory/transactions`의 `PUTAWAY`. 한 쪽이 20건이라 기간이 길면 여러 쪽을 읽는다 |
| 일별 출고 수량, 출고처별 출고 수량 | `/api/outbound-orders/performance`(`groupBy=DATE`, `CUSTOMER`) |
| 피킹 평균 소요 시간, 작업자별 피킹 완료, 피킹 부족 사유 | `/api/picking-tasks/productivity/daily`, `/productivity`, `/short-reasons`. 출고 담당자와 조직 관리자에게만 보인다 |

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
- 로그인 응답의 `Refresh-Token` 헤더에 refresh 토큰(30분)이 온다. `api/client.js`는 `401`을 받으면 `POST /api/auth/refresh`로 한 번 재발급하고 같은 요청을 다시 보낸다. 재발급이 거절되면 로그인 화면으로 보내고, 서버에 닿지 않으면 로그인 정보를 남긴다. 로그아웃은 `POST /api/auth/logout`으로 refresh 토큰도 폐기한다. 화면 코드에서 따로 처리하지 않는다.
- 모든 탭과 창이 같은 토큰을 쓴다. 클릭·키 입력·스크롤이 있으면 `renewSession`이 만료 전에 재발급해 30분을 다시 세고, 화면이 스스로 하는 조회는 시간을 늘리지 않는다. 한 창에서 로그아웃하면 다른 창도 로그아웃된다.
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

- [ ] `npm run lint`, `npm test`, `npm run build`가 통과한다
- [ ] `package.json`을 바꿨다면 `package-lock.json`도 함께 커밋한다
- [ ] `node_modules/`, `dist/`, `.env.local`은 커밋하지 않는다
- [ ] 화면을 브라우저에서 직접 확인했다(좁은 화면 포함)

`npm ci`는 `node_modules`를 지우고 다시 설치하므로 개발 서버를 끄고 실행한다. CI의 `frontend` 작업도 `npm ci`, `lint`, `build`를 실행한다.

## 7. 배포와 남은 일

### 배포

React 화면은 백엔드와 따로 GitHub Pages에 배포한다. 배포한 화면은 누구나 볼 수 있다.

- 주소: `https://devdash-boot.github.io/Food-Logistics-Inventory/`
- 시점: `main`에 머지하면 CI의 `pages` job이 배포한다. 서버 검사나 서버 배포가 실패하면 화면도 올리지 않는다. PR에서는 검사와 빌드만 한다.
- 처음 한 번: 저장소 `Settings → Pages → Source`를 `GitHub Actions`로 바꾼다. 바꾸지 않으면 `pages` job이 실패한다.

화면을 고칠 때 지킬 점은 다음과 같다.

- 빌드 결과는 저장소 이름 경로를 쓴다(`vite.config.js`의 `base`). `npm run preview`도 `/Food-Logistics-Inventory/`에서 열린다.
- `public/`의 파일을 코드에서 가리킬 때는 `/파일명`이 아니라 `import.meta.env.BASE_URL`을 붙인다.
- 배포 화면이 호출할 API 주소는 `ci.yml`의 `VITE_API_BASE_URL`이다. 서버의 HTTPS와 CORS 설정은 [AWS 배포](AWS-배포.md#https와-cors-설정)를 따른다.
- 새로 고침하면 화면은 보이지만 HTTP 상태 코드는 404다(`404.html` 복사본을 쓰기 때문).

### 남은 일

| 할 일 | 언제 | 내용 |
|---|---|---|
| 파트별 화면에서 API 연결 | 파트별 화면 작업 시 | 로그인과 API 호출 코드는 이미 있다. 4절의 주의사항을 따른다 |
| mustache 화면 제거 | 모든 화면을 옮긴 뒤 | #96. 그 전에는 지우지 않는다 |

## 참고

- [React 강의 노트](https://insertvalue2.github.io/lecture-react/): 17장(React Router), 22장(빌드와 배포)
- [화면 SPA 전환 가이드](화면-SPA-전환-가이드.md), [API 명세](../설계/API-명세.md), [로컬 개발 환경](로컬-개발-환경.md)
