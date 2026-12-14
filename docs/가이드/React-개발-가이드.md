# React 개발 가이드 — 사용 방법과 주의사항

`frontend/`의 React 화면을 실행하고 고치는 방법, 작업할 때 지킬 점을 정리한다. SPA의 개념과 전환 배경은 [화면 SPA 전환 가이드](화면-SPA-전환-가이드.md), DB와 백엔드 실행은 [로컬 개발 환경](로컬-개발-환경.md)을 본다.

> 지금 React 화면은 **틀만 있다.** API 호출, 로그인, 토큰 처리는 아직 없고 버튼과 입력칸은 비활성화되어 있다. 업무 화면은 옮기기 전까지 mustache를 쓴다.

## 1. 구성

| 도구 | 역할 |
|---|---|
| Node.js 24 | 실행 환경. 버전은 `frontend/.nvmrc` |
| Vite | 개발 서버와 빌드 |
| React 19 (JavaScript) | 화면 |
| React Router 8 (`react-router`) | 주소에 따라 화면 전환 |
| Tailwind CSS 4, daisyUI 5 | 디자인 |

```text
frontend/
  index.html
  vite.config.js
  public/            그대로 복사되는 파일(favicon)
  src/
    main.jsx         시작점. BrowserRouter로 앱을 감싼다
    App.jsx          주소와 화면 연결
    index.css        Tailwind와 색 테마(wms)
    config/pages.js  메뉴와 목록 화면의 문구·표 항목
    layouts/         공통 틀(왼쪽 메뉴, 상단)
    pages/           화면
```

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

### 목록 화면의 문구와 표 항목

`src/config/pages.js`만 고친다. 메뉴, 제목, 버튼 이름, 검색 안내, 표 머리글이 여기에 있다.

### 실제 기능을 가진 화면으로 바꾸기

1. `src/pages/`에 화면 파일을 만든다(예: `OutboundPage.jsx`).
2. `App.jsx`에서 그 주소의 라우트를 새 화면으로 연결한다. `pages.js`의 항목으로 만드는 라우트에서 해당 주소는 빼고, 메뉴 항목은 남긴다.
3. 자기 담당 화면만 고친다. 공통 파일(`Layout.jsx`, `App.jsx`, `pages.js`, `index.css`)은 충돌하기 쉬우므로 고치기 전에 팀에 알린다.

### 화면에서 지킬 점

- 앱 안의 이동은 `<a href>`가 아니라 `<Link>`·`<NavLink>`를 쓴다. `<a>`는 앱을 처음부터 다시 불러온다.
- 화면 값은 `state`로 바꾼다. DOM을 직접 고치지 않는다.
- 목록을 그릴 때는 항목마다 고유한 `key`를 준다.
- `state`의 배열·객체는 직접 바꾸지 말고 새 값을 만든다.
- 색은 `text-primary`, `bg-base-200`처럼 테마 이름으로 쓴다. 색 값은 `index.css`에서만 바꾼다.
- 컴포넌트 파일에서는 컴포넌트만 `export`한다. 다른 값을 함께 내보내면 `lint`가 알려 주고 저장 즉시 반영이 끊길 수 있다.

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
| 화면에 글자만 나오고 디자인이 없다 | `vite.config.js`를 바꾸거나 패키지를 설치했다면 개발 서버를 껐다 켠다 |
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
| API 호출·로그인 연결 | 파트별 화면 작업 시 | 4절의 주의사항을 따른다 |
| mustache 화면 제거 | 모든 화면을 옮긴 뒤 | #96. 그 전에는 지우지 않는다 |

## 참고

- [React 강의 노트](https://insertvalue2.github.io/lecture-react/): 3장(Tailwind·daisyUI), 17장(React Router), 22장(빌드와 배포)
- [화면 SPA 전환 가이드](화면-SPA-전환-가이드.md), [API 명세](../설계/API-명세.md), [로컬 개발 환경](로컬-개발-환경.md)
