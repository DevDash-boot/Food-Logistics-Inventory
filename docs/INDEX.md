# INDEX

> 프로젝트 문서 목록이다. AI 에이전트는 문서가 필요한 질문을 받으면 이 파일부터 읽고, 맞는 문서만 연다.
> 요약은 문서를 고르는 용도이므로 답변은 반드시 원문 문서를 열어 확인한 뒤 한다.
>
> - `docs/` 아래 문서를 추가·이름 변경·삭제하면 같은 PR에서 이 파일도 고친다. CI가 누락을 검사한다.
> - 요약에는 날짜·PR 번호처럼 시간이 지나면 틀려지는 내용을 쓰지 않고, 문서가 다루는 범위만 쓴다.
> - 팀 공통 규칙의 원본은 저장소 루트의 `AGENTS.md`, 실행 방법은 `README.md`다.

```yaml
docs:
- path: docs/프로젝트/프로젝트-개요.md
  title: 프로젝트 개요·목적과 구현 범위, 핵심 업무 흐름
  summary: 식품 물류센터 WMS의 목적, MVP 범위(2D 화면·백엔드 API, 3D는 확장), 입고부터 출고·반품까지의 핵심 흐름도와 주요 일정을 정리한다
  keywords:
  - 프로젝트 개요
  - 목적
  - 범위
  - MVP
  - 핵심 흐름
  - 입고
  - 출고
  - 반품
  - Three.js
  - 3D

- path: docs/기획/초기-기획안.md
  title: 초기 기획안·프로젝트 시작 시점의 범위, 역할, 일정, 위험 요소
  summary: 프로젝트 착수 때 작성한 기획안 원문. 개요, 포함·제외·선택 범위, 핵심 업무 흐름, 기능별 Issue와 담당, 핵심 규칙, 데이터 모델, 기술 스택, 역할 분담, 주차별 일정, 위험과 대응, 협업 방식을 담는다
  keywords:
  - 초기 기획안
  - 기획서
  - 최초 계획
  - 범위
  - 역할 분담
  - 위험 요소
  - 발표

- path: docs/기획/중기-기획안.md
  title: 중기 기획안·일정 중반의 진행 상황과 남은 계획
  summary: 일정 중반 스냅샷. Issue별 완료·진행 중·미착수 상태, 초기 기획안 대비 바뀐 범위와 기술 결정, 일정 대비 평가, 남은 일의 우선순위와 일정, 위험과 대응을 정리한다
  keywords:
  - 중기 기획안
  - 중간 점검
  - 진행 상황
  - 진척
  - 남은 일
  - 범위 변경
  - 발표

- path: docs/설계/기능-목록.md
  title: 기능 목록·기능별 상태 흐름과 핵심 규칙, 주요 엔터티
  summary: 기준정보부터 입고·검수·격리·적치, LOT 재고·이동·실사, 출고·FEFO 할당·피킹·출고 확정, 반품·재입고·폐기, 게시판, 권한·감사, 공통 API, 인프라, AI 도우미, 3D까지 기능별 상세 동작과 상태 흐름, 지켜야 할 규칙, 관련 엔터티, 제외 기능을 정리한다
  keywords:
  - 기능 목록
  - 상태 흐름
  - 핵심 규칙
  - 입고 검수
  - 격리
  - 반송
  - 적치
  - LOT
  - 유통기한
  - 재고 이동
  - 실사
  - 재고 조정
  - FEFO
  - 할당
  - 피킹
  - 출고 확정
  - 반품
  - 재입고
  - 폐기
  - 제외 기능
  - 출고처 추적
  - 온도 불량
  - 카테고리
  - 만료 재고 폐기

- path: docs/설계/도메인-모델.md
  title: 도메인 모델·파트별 기준 엔터티와 핵심 재고 정책
  summary: 입고·재고·출고·게시판·반품·공통 영역별 엔터티 이름 목록과 FEFO, 만료 상품 출고 금지, 할당·가용 수량 분리, 거래 이력 추적 정책을 짧게 정리한다
  keywords:
  - 도메인 모델
  - 엔터티 목록
  - InventoryLot
  - InventoryBalance
  - InventoryTransaction
  - Allocation
  - 가용 수량
  - 할당 수량
  - 만료 LOT

- path: docs/설계/3D-실적-연동.md
  title: 3D 화면 피킹·적치 실적 연동 설계
  summary: 메인 3D 화면의 지게차가 실제 피킹·적치 작업의 위치에서 기다리고 실적이 입력되면 옮기는 동작, 위치 코드를 랙에 놓는 규칙, 확인 방법을 정리한 설계
  keywords:
  - 3D
  - 디지털 트윈
  - 피킹
  - 적치
  - 지게차
  - 실적 연동

- path: docs/설계/ERD.md
  title: ERD·엔터티 관계도와 컬럼, 상태값 기준
  summary: 재고 설계 원칙(상품·LOT·위치 단위 추적, 가용·할당·격리 수량 분리, 조직 단위 데이터 분리), 전체 Mermaid ERD와 파트별(계정·입고·재고·출고·반품·구독·게시판) ERD, 테이블·코드 매핑, 입고·적치·출고·반품 등의 상태값 기준을 정리한다
  keywords:
  - ERD
  - 테이블
  - 컬럼
  - 관계
  - 스키마
  - Mermaid
  - 상태값
  - enum
  - 엔터티 필드
  - 조직 범위
  - organization_id
  - RefreshToken

- path: docs/설계/기술-스택.md
  title: 기술 스택·아키텍처와 프로필, 기술 선택 이유
  summary: Java 21·Spring Boot·Spring Security·MySQL·H2·springdoc·Docker 등 사용 기술 표, 화면과 /api 요청 처리 흐름도, 기본·local·docker 프로필별 DB와 Swagger 노출, JWT 인증을 포함한 기술 선택 이유, 동시성·정합성 방식, 화면 SPA 전환 요약을 정리한다
  keywords:
  - 기술 스택
  - 아키텍처
  - Spring Boot
  - Java 21
  - MySQL
  - H2
  - SPA 전환
  - React
  - 프로필
  - JWT 인증
  - refresh 토큰
  - 실무 확장 과제
  - 동시성 방식
  - 시간대

- path: docs/가이드/화면-SPA-전환-가이드.md
  title: 화면 SPA(React) 전환 가이드·개념과 변경점, 실행 방법
  summary: 프론트와 백엔드 실행 요약을 맨 앞에 두고, mustache에서 React SPA로 전환하는 내용을 처음 보는 사람도 이해하도록 정리한다. 서버 렌더링과 SPA의 차이, React 용어, 출처·CORS·사전 요청, 토큰 재발급 흐름, 전환 후 달라지는 파일·설정·Docker·CI, 백엔드와 프론트 개발 서버 실행·빌드·테스트 방법, 문제 해결, 용어 사전, 전환 순서를 다룬다
  keywords:
  - SPA 전환
  - React
  - mustache
  - CORS
  - 사전 요청
  - 출처
  - 프론트엔드 실행
  - npm
  - Vite
  - 개발 서버
  - 토큰 재발급
  - 전환 순서

- path: docs/프로젝트/설계-결정-기록.md
  title: 설계 결정 기록·결정 근거와 상태, 영향 문서
  summary: 세션에서 JWT로 바꾼 인증 결정, 임시 API 허용, H2 제한, RDS·S3 선택, 오류 응답·404 은닉, mustache 화면과 SPA 전환, 포트원 테스트 채널, 핵심 불변식 등 팀이 정한 결정을 날짜·근거·영향 문서와 함께 표로 남기고, 결정을 바꾸는 절차를 정리한다
  keywords:
  - 설계 결정
  - 결정 기록
  - 근거
  - 왜 이렇게
  - 세션
  - JWT
  - 대체됨
  - 영향 문서

- path: docs/설계/코드-컨벤션.md
  title: 코드 컨벤션·패키지 구조, 계층별 책임, 클래스 이름 규칙
  summary: com.foodlogistics 아래 영역별 패키지 트리(account·inbound·inventory·outbound·returnquality·subscription·board·common), 계층별 책임, Controller·Service·Repository·Req·Res 이름 규칙, 테이블 이름과 응답·예외·JPA·트랜잭션·테스트 기준을 정리한다
  keywords:
  - 코드 컨벤션
  - 패키지 구조
  - 네이밍
  - 계층
  - Controller
  - Service
  - Repository
  - Req
  - Res
  - 트랜잭션
  - 조직 범위

- path: docs/설계/클래스-다이어그램.md
  title: 클래스 다이어그램·영역별 클래스 책임과 호출 관계
  summary: 계정, 입고, 재고, 출고, 반품·품질, 구독·결제, 게시판, 공통 영역의 Controller·Service·Repository·Entity 관계를 Mermaid classDiagram으로 보이고, 영역별 구현 시 핵심 확인점과 패키지 배치 기준을 정리한다
  keywords:
  - 클래스 다이어그램
  - classDiagram
  - 클래스 책임
  - 호출 관계
  - 패키지 배치
  - PaymentGateway
  - AllocationService
  - ShipmentService

- path: docs/설계/API-명세.md
  title: API 명세·공통 응답·에러 형식과 엔드포인트 목록
  summary: Base path와 상태 코드 규칙, 성공 응답 {data, message, timestamp}과 에러 응답 {code, message, timestamp, errors} 형식, 공통 에러 코드표, 파트별 REST 엔드포인트, 할당·확정의 동시성 기준을 정리한다
  keywords:
  - API
  - 엔드포인트
  - REST
  - 응답 형식
  - ApiResponse
  - 에러 응답
  - ErrorResponse
  - 에러 코드
  - ApiException
  - 상태 코드
  - 페이징
  - 동시성
  - 중복 할당
  - 중복 확정

- path: docs/기능/구독-결제.md
  title: 구독·결제·포트원 테스트 결제와 구독 상태 접근 제한
  summary: WMS 월 구독 수익 구조의 포함·제외 범위, 조직 단위 구독과 포트원 빌링키 정기결제, 엔터티·상태 전이, 해지·환불·갱신 실패 처리, 웹훅 멱등성과 서버 검증 규칙, 구독 상태에 따른 업무 API 차단, 테스트 시나리오를 정리한다
  keywords:
  - 구독
  - 결제
  - 포트원
  - PortOne
  - 토스페이먼츠
  - 간편결제
  - 빌링키
  - 정기결제
  - 환불
  - 해지
  - 웹훅
  - 플랜

- path: docs/기능/출고-피킹-절차.md
  title: 출고·피킹 절차·처리 순서와 상황별 업무 규칙
  summary: 출고 요청·할당·피킹·검수·확정 순서, 확정 전 확인 사항, 할당과 피킹 중 부족, 검수 불합격 재작업, 할당 해제와 취소가 가능한 상태를 업무 용어로 정리한다. AI 도우미 문서 질의 대상이다
  keywords:
  - 출고 절차
  - 피킹
  - 할당
  - 검수 불합격
  - 재피킹
  - 부족 사유
  - 출고 확정
  - 할당 해제
  - 출고 취소

- path: docs/기능/게시판.md
  title: 게시판·공지사항과 인수인계 설계, 인덱스 실습
  summary: 공지사항·인수인계 게시판의 포함·제외 범위, 접근 방식 비교, 엔터티와 API, 권한 규칙, 30만 건 인덱스 실습 방법과 측정 표, 일정, 테스트와 완료 조건을 정리한다
  keywords:
  - 게시판
  - 공지사항
  - 인수인계
  - 댓글
  - 인덱스
  - EXPLAIN ANALYZE
  - 더미 데이터
  - 실행 계획

- path: docs/프로젝트/작업-분배.md
  title: 작업 분배·A/B/C/D 담당 이슈와 코드 경계, 충돌 최소화 규칙
  summary: 파트별 주담당·협업 이슈 번호, 작업량 균형 기준, 패키지 경계(inbound·inventory·outbound·returnquality·board·common), 브랜치 규칙, PR 충돌 최소화와 PR 담당 기준, 인수인계 방법을 정리한다
  keywords:
  - 작업 분배
  - 역할
  - 담당
  - 누가 뭘
  - 이슈 번호
  - 파트
  - 패키지 경계
  - 충돌
  - 공통 파일
  - 인수인계

- path: docs/프로젝트/팀-작업-규칙.md
  title: 팀 작업 규칙·GitHub 흐름과 Issue 구성, Daily Report 양식
  summary: 파트별 담당 범위, Issue부터 Merge까지의 GitHub 작업 흐름, Issue에 반드시 넣을 항목(엔터티·기능·테스트·브랜치·작업 원칙), 매일 남기는 Daily Report 댓글 양식을 정리한다
  keywords:
  - 팀 규칙
  - GitHub 흐름
  - Issue 작성
  - Project 카드
  - 브랜치 예시
  - PR
  - Daily Report
  - 데일리
  - 댓글 양식

- path: docs/프로젝트/개발-일정.md
  title: 개발 일정·주차별 파트 병렬 진행과 산출물
  summary: A·B·C·D가 1~5주차를 병렬로 진행하는 원칙과 Issue 간 선행 관계(연관이 적은 것 먼저), 주차별 파트별 담당 Issue, 공통 일정, 파트 간 계약·연동 시점, 산출물, 3D 확장 목표를 표로 정리한다
  keywords:
  - 일정
  - 스케줄
  - 마감
  - 주차
  - 날짜별 작업
  - 발표
  - 배포
  - 산출물

- path: docs/테스트/테스트-전략.md
  title: 자동 테스트 전략·실행 방법과 폴더별 담당, 필수 확인 항목
  summary: 전체·영역별 테스트 실행 명령과 CI 실행 시점, 도메인 폴더와 담당 파트, 단위·서비스·API 계약·동시성 테스트의 구분, 기능마다 확인할 항목, 작성 규칙, H2와 가짜 재고 구현의 한계를 정리한다
  keywords:
  - 자동 테스트
  - 테스트 전략
  - 단위 테스트
  - 통합 테스트
  - 동시성 테스트
  - JUnit
  - MockMvc
  - gradlew test
  - H2

- path: docs/테스트/자동/board.md
  title: 자동 테스트 board — 공지사항·인수인계·댓글
  summary: 게시판 API 테스트의 실행 명령과 영역별 시나리오(공지, 입력값 경계, 인수인계, 댓글, 권한, 감사 로그, 조직 범위·글 유형·인증), 아직 확인하지 못하는 것
  keywords:
  - 자동 테스트
  - board
  - 게시판

- path: docs/테스트/자동/common.md
  title: 자동 테스트 common — 공통 응답·예외·페이징
  summary: 공통 응답과 예외 처리, 401·403 형식, 페이징 검증 테스트 클래스와 실행 명령
  keywords:
  - 자동 테스트
  - common

- path: docs/테스트/자동/inbound.md
  title: 자동 테스트 inbound — 입고 등록·검수·확정·격리·적치
  summary: 입고 API 응답, 일부 품목 미도착과 사유 검증, 부분 합격과 LOT 연결, 격리·반송, 적치 보류·재개, 동시 완료와 재고·거래 이력의 정합성 검증 범위를 설명한다
  keywords:
  - 미도착
  - 입고 중 상품 삭제
  - 격리 잔량
  - 자동 테스트
  - inbound
  - 입고 확정
  - 부분 적치
  - InboundPutawayTest

- path: docs/테스트/자동/outbound.md
  title: 자동 테스트 outbound — 출고·FEFO 할당·피킹·검수·확정
  summary: 출고 요청, 출고처, FEFO 할당, 피킹·출고 검수, 출고 확정 테스트 클래스와 실행 명령, 가짜 재고의 한계
  keywords:
  - 자동 테스트
  - outbound
  - 피킹
  - 출고 검수
  - 출고 확정

- path: docs/테스트/자동/subscription.md
  title: 자동 테스트 subscription — 구독·결제·접근 제한·웹훅
  summary: 구독 신청·첫 결제, 해지·환불, 갱신 스케줄러, 구독 상태에 따른 업무 API 접근 제한, 포트원 웹훅 테스트의 실행 명령과 클래스별 확인 항목
  keywords:
  - 자동 테스트
  - subscription
  - 구독
  - 결제
  - 환불
  - 웹훅

- path: docs/테스트/자동/account.md
  title: 자동 테스트 account — 가입·로그인·사용자
  summary: 가입, 로그인, 직원 생성 테스트 클래스와 실행 명령
  keywords:
  - 자동 테스트
  - account

- path: docs/테스트/자동/returnquality.md
  title: 자동 테스트 returnquality — 반품·검수
  summary: 반품 접수·검수·재입고·격리·폐기와 만료 재고 폐기의 자동 테스트 결과, MySQL 검증 및 실행 명령
  keywords:
  - 자동 테스트
  - returnquality

- path: docs/가이드/트러블슈팅.md
  title: 트러블슈팅 기록 규칙·문제 기록 순서
  summary: 문제 요약부터 재현 조건, 로그, 가설, 근본 원인, 수정·검증, 재발 방지까지 장애·오류를 기록하는 순서와 민감 정보를 남기지 않는 규칙, 파트 C의 설계 문제(중복 할당, 교착, 리콜과 확정의 경합, H2·MySQL 차이, 감사 로그, 배포 순서)와 예상 문제, 발표용 질문, 배포 중 겪은 Maven 429·EC2 폴더 누락 기록을 정리한다
  keywords:
  - 트러블슈팅
  - 오류 기록
  - 장애
  - 원인 분석
  - 동시성
  - 교착
  - 발표
  - 재발 방지
  - 로그

- path: docs/가이드/React-개발-가이드.md
  title: React 개발 가이드·frontend 사용 방법과 주의사항
  summary: frontend 폴더 구성과 실행 방법, 입고·격리·적치·계정 화면의 주소와 권한, API 연결과 토큰 처리, 문제 해결, PR 전 확인 항목, GitHub Pages 배포, three.js 설치와 메인 3D 화면의 실시간 값 연결을 정리한다
  keywords:
  - 입고·계정 화면
  - React
  - three.js
  - 3D 창고
  - frontend
  - Vite
  - React Router
  - npm
  - CORS
  - 주의사항

- path: docs/가이드/로컬-개발-환경.md
  title: 로컬 개발 환경·Docker MySQL과 앱 실행 방법
  summary: 개발 중 MySQL만 Docker로 띄우고 앱은 IntelliJ에서 local 프로필로 실행하는 방법, .env 변수와 MySQL 포트(3306·3307) 변경, 앱까지 Docker로 실행하는 방법과 차이, 상태 확인·중지·초기화, 프론트엔드(React) 개발 서버 실행과 Node 버전, 자주 막히는 상황을 정리한다
  keywords:
  - 로컬 실행
  - React
  - Node.js
  - npm run dev
  - 개발 환경
  - Docker
  - docker compose
  - MySQL
  - .env
  - 포트
  - 3307
  - local 프로필
  - Swagger UI

- path: docs/가이드/Swagger-사용법.md
  title: Swagger 사용법·로그인부터 파트별 API 호출 순서
  summary: local 프로필에서 Swagger UI를 열고 조직 가입·로그인·Authorize에 토큰을 넣는 방법, 권한별 호출 범위, 재고·입고·출고·반품·구독·게시판 파트별 호출 순서와 예시 요청 본문, Swagger에 안 보이는 API, 자주 막히는 응답을 정리한다
  keywords:
  - Swagger
  - Swagger UI
  - API 호출
  - 로그인
  - Authorize
  - 토큰
  - 예시 요청
  - 수동 테스트

- path: docs/가이드/Flyway-마이그레이션.md
  title: Flyway 마이그레이션 사용 방법·DB 스키마 변경 절차
  summary: 프로필별 Flyway와 ddl-auto 동작, 마이그레이션 파일 위치와 이름 규칙, 파일을 추가해야 하는 변경, 작업 순서, 적용한 파일 수정 금지, 기존 DB baseline 처리, 자주 막히는 상황을 정리한다
  keywords:
  - Flyway
  - 마이그레이션
  - DB 스키마
  - ddl-auto
  - validate
  - baseline
  - checksum
  - V1__init.sql

- path: docs/가이드/AWS-배포.md
  title: AWS 배포·GitHub Actions CI/CD와 ECR·EC2 배포, 롤백 절차
  summary: test·deploy job이 언제 실행되는지, 문서의 계정 ID·EC2 IP·공개키 등 값이 누구 것이고 어디서 확인하는지, 필요한 GitHub Secrets와 AWS(ECR·IAM·보안 그룹) 준비, EC2의 Docker·compose.yaml·.env 구성, 자동·수동 배포 실행과 /api/health 확인, 팀원 API 사용과 SSH 키 등록·서버 사용 규칙, 자동·수동 롤백과 검증 방법, 한계, 자주 막히는 상황을 정리한다
  keywords:
  - 배포
  - AWS
  - EC2
  - ECR
  - CI/CD
  - GitHub Actions
  - ci.yml
  - Secrets
  - 롤백
  - 헬스체크
  - workflow_dispatch
  - compose.yaml
  - 팀원 접속
  - SSH
  - authorized_keys
  - 계정 ID

- path: docs/가이드/Spring_AI.md
  title: Spring AI 기본 정리·개념과 코드 예시
  summary: AI 도우미 구현에 필요한 Spring AI 개념, Ollama 준비, 의존성·설정, ChatClient, Structured Output, Advisors, VectorStore, 모듈형 RAG와 평가, Tool Calling·MCP, Session Memory, Observability, Multimodality의 예시와 안전 수칙을 정리한다
  keywords:
  - Spring AI
  - Ollama
  - ChatClient
  - Structured Output
  - Tool Calling
  - Advisor
  - RAG
  - MCP
  - Session Memory
  - Observability
  - build.gradle

- path: docs/기능/AI-RAG-문서질의.md
  title: 선택 기능 Spring AI 기반 WMS AI 도우미
  summary: 입력 도우미(변경안 확인·적용·되돌리기), 읽기 전용 조회, 문서 질의 RAG의 포함·제외 범위, 구조, 구현 순서, 엔터티·DTO, API, 작업 원칙, 로컬 실행·시연 방법, 완료·진행 조건을 정리한다
  keywords:
  - AI 도우미
  - 입력 도우미
  - Tool Calling
  - RAG
  - Spring AI
  - 문서 질의
  - 챗봇
  - VectorStore
  - ChatClient
  - 임베딩
  - assistant
  - 선택 기능

- path: docs/테스트/자동/assistant.md
  title: 자동 테스트 assistant — AI 도우미
  summary: AI 도우미의 변경안 검증, API, RAG, Tool 조회 테스트 클래스와 실행 명령, 진짜 모델을 부르는 답변 평가의 실행 방법
  keywords:
  - 자동 테스트
  - assistant
  - AI 도우미
  - 답변 평가

- path: docs/테스트/수동/C-AI-도우미.md
  title: 파트 C 수동 테스트 — AI 도우미
  summary: AI 도우미의 테스트 시나리오와 입력 도우미, 조회, 문서 질의, 대화 유지, 장애, 화면을 직접 실행한 결과, 발견한 문제
  keywords:
  - 수동 테스트
  - AI 도우미
  - Ollama
  - RAG

- path: docs/테스트/수동/A-입고-사용자.md
  title: 파트 A 수동 테스트 — 입고·사용자
  summary: 사용자 계정·로그인, 입고 검수·확정, 일부 품목 미도착, 격리·반송, 적치를 직접 실행해 결과를 기록하는 표
  keywords:
  - 미도착
  - 입고 중 상품 삭제
  - 상품 삭제 동시 요청
  - 수동 테스트
  - 입고
  - 적치
  - 로그인

- path: docs/테스트/수동/B-재고-창고.md
  title: 파트 B 수동 테스트 — 재고·창고
  summary: 상품·위치 규칙, LOT·유통기한 재고, 실사·조정, 위치 이동을 직접 실행해 결과를 기록하는 표
  keywords:
  - 수동 테스트
  - 재고
  - 실사
  - LOT

- path: docs/테스트/수동/C-출고-공통.md
  title: 파트 C 수동 테스트 — 출고·공통
  summary: FEFO 할당, 출고 요청·피킹·확정, 공통 응답·페이징, Swagger, 권한, 배포, 게시판 확인 결과를 기록하는 표
  keywords:
  - 수동 테스트
  - 출고
  - FEFO
  - Swagger

- path: docs/테스트/수동/D-반품-구독-감사.md
  title: 파트 D 수동 테스트 — 반품·구독·감사
  summary: 반품 접수·검수·재입고·폐기, 감사 로그, 구독 결제·해지·환불을 직접 실행해 결과를 기록하는 표
  keywords:
  - 수동 테스트
  - 반품
  - 구독
  - 감사 로그

- path: docs/테스트/수동/통합-흐름.md
  title: 통합 수동 테스트 — 입고에서 반품까지 흐름과 불변식
  summary: 입고→재고→출고→반품 전체 흐름과 핵심 불변식, 구독·권한·조직 격리를 확인하는 표
  keywords:
  - 수동 테스트
  - 통합
  - 불변식

- path: docs/발표/Flow-WMS-12월31일-발표.pptx
  title: 시연용 발표 자료(PPTX)
  summary: WMS 용어, 만든 이유, 파트 A~D의 핵심 기능과 화면을 담은 시연 중심 발표 슬라이드
  keywords:
  - 발표 자료
  - PPT
  - 시연
  - 용어

- path: docs/프로젝트/최종-보고서.pdf
  title: 최종 프로젝트 보고서(PDF)
  summary: 프로젝트 소개, 팀 역할과 일정, 시스템 설계, 파트별 기능, 테스트·배포, 트러블슈팅, 한계와 개선점을 2026-12-31 기준으로 정리한 최종 보고서
  keywords:
  - 최종 보고서
  - 결과 보고
  - 산출물
  - 트러블슈팅

- path: docs/시연영상/00-전체-시연.mp4
  title: 전체 시연 영상(자막, MP4)
  summary: 입고부터 재고·출고·반품, 구독·결제, AI 도우미까지 화면을 조작하며 자막으로 설명하는 전체 시연 영상
  keywords:
  - 시연 영상
  - 자막
  - 전체 시연

```
