# Flyway 마이그레이션 사용 방법

DB 테이블은 Flyway가 SQL 파일로 만들고, Hibernate는 엔티티와 테이블이 맞는지만 확인한다(`ddl-auto: validate`).

## 프로필별 동작

| 실행 방식 | DB | Flyway | `ddl-auto` |
|---|---|---|---|
| 기본(프로필 없음)·자동 테스트 | H2 | 끔 | Spring Boot 기본값(`create-drop`) |
| `local`, `docker` | MySQL | 켬, `baseline-on-migrate: true` | `validate` |
| `prod` | MySQL | 켬 | `validate` |

앱이 뜰 때 아직 적용하지 않은 파일을 버전 순서대로 실행하고, 이력을 `flyway_schema_history` 테이블에 남긴다. 따로 실행하는 명령은 없다.

## 파일 위치와 이름

```text
src/main/resources/db/migration/
  V1__init.sql                      # 초기 스키마
  V20261215_1__add_picking.sql      # 이후 변경 예시
```

- 형식은 `V<버전>__<설명>.sql`이다. 버전과 설명 사이의 밑줄은 **두 개**다.
- 새 파일의 버전은 `<작성 날짜>_<순번>`으로 한다. 아래 "버전 번호 정하는 방법"을 따른다.

## 버전 번호 정하는 방법

파일을 쓰는 사람이 `<그날 날짜>_<순번>`(예: `V20261221_1`)을 정한다. 순번은 같은 날짜로 `main`과 내 브랜치에 이미 있는 파일을 보고 그다음 번호를 쓴다. 브랜치마다 따로 쓰므로 다른 브랜치와 겹칠 수 있고, 겹치면 **나중에 병합하는 쪽이** 병합 전에 자기 파일의 날짜나 순번을 바꾼다. 버전이 겹쳐도 자동 테스트(H2, Flyway 끔)는 통과하고 MySQL에서만 앱이 켜지지 않으므로, `MigrationVersionTest`가 파일 이름만 보고 중복과 형식 오류를 막는다. 이미 `main`에 병합한 파일은 번호를 바꾸지 않는다.

## 언제 파일을 추가하나

| 추가한다 | 추가하지 않는다 |
|---|---|
| 엔티티(테이블)·필드 추가, 삭제, 이름 변경 | Service·Controller 로직 변경 |
| 타입, `length`, `nullable`, `unique`, 인덱스, 연관관계 변경 | DTO(Req·Res) 변경 |
| enum 값 추가·이름 변경(`ENUM` 컬럼이다) | Repository 조회 메서드 변경 |

enum 값 변경은 `validate`가 잡지 못할 수 있다. 빠뜨리면 기동은 되고 저장할 때 실패하므로 직접 확인한다.

## 번호가 뒤늦게 들어온 마이그레이션

운영·도커·로컬 프로필은 모두 `out-of-order: true`다. 다른 브랜치가 나중에 머지돼 이미 적용된 버전보다 낮은 번호의 파일이 들어와도 앱이 시작할 때 적용한다. 이 설정이 없으면 `Detected resolved migration not applied to database`로 앱이 시작하지 못하고, 배포는 헬스체크 실패로 롤백된다(12/18~12/21 배포 실패의 원인). 이미 적용된 파일의 이름이나 내용은 바꾸지 않는다.

## 작업 순서

1. 엔티티를 고친다.
2. 바뀐 부분을 SQL 파일로 쓴다.

   ```sql
   -- V20261215_1__add_outbound_memo.sql
   alter table outbound_order_tb add column memo varchar(255);

   -- enum은 기존 값을 포함해 전체 목록을 다시 적는다.
   alter table allocation_tb
       modify column status enum ('ALLOCATED','PICKED','RELEASED','SHIPPED','CANCELLED') not null;
   ```

   기존 행이 있는 테이블에 `not null` 컬럼을 추가할 때는 `default`를 함께 지정한다.

3. `local` 프로필로 앱을 실행한다. 로그의 `Successfully applied`와 정상 기동을 확인한다.
4. PR에 엔티티와 SQL 파일을 함께 올린다.

자동 테스트는 H2를 쓰고 Flyway를 끄므로 **마이그레이션 SQL을 검사하지 않는다.** 3번은 MySQL로 직접 확인해야 한다.

## 규칙

- 적용한 파일(특히 `main`에 병합한 파일)은 수정하거나 지우지 않는다. checksum이 달라지면 기동에 실패한다. 고칠 것은 새 파일로 추가한다.
- DB에 접속해 테이블을 직접 바꾸지 않는다.
- 다른 브랜치가 먼저 병합되어 내 파일의 날짜가 이미 적용된 버전보다 앞서면, 병합 전에 파일 이름의 날짜를 올린다.

## 도입 전에 만든 DB

`local`·`docker` DB에 테이블이 이미 있으면 첫 실행에서 `V1`을 실행하지 않고 적용된 것으로 기록(baseline)한다. 기존 테이블이 지금 엔티티와 다르면 `validate`에서 실패한다. 데이터를 버려도 되면 볼륨을 지우고 다시 만든다.

```powershell
docker compose down -v
```

Docker로 띄운 로컬 MySQL의 스키마만 비우고 마이그레이션을 처음부터 다시 적용하려면 스크립트를 쓴다. 볼륨 전체를 지우는 것보다 빠르고, `prod` 프로필이나 다른 컴퓨터의 DB는 거부한다.

```powershell
.\scripts\reset-local-db.ps1
```

데이터베이스 이름을 직접 입력해야 지워진다. 확인을 건너뛰고 앱 컨테이너까지 다시 켜려면 `-Yes -RestartApp`을 붙인다.

`prod`는 baseline을 하지 않는다. 빈 DB로 시작해야 하며, 테이블이 있는데 이력이 없으면 기동에 실패한다.

## 자주 막히는 상황

| 로그 | 원인과 조치 |
|---|---|
| `Schema validation: missing table` / `missing column` | 엔티티를 고치고 SQL 파일을 빠뜨렸다. 새 파일을 추가한다. |
| `Migration checksum mismatch` | 적용한 파일을 수정했다. 원래 내용으로 되돌리고 새 파일을 추가한다. |
| `Detected resolved migration not applied to database` | 새 파일의 버전이 이미 적용된 버전보다 낮다. 이름의 날짜를 올린다. |
| `Detected applied migration not resolved locally` | 다른 브랜치의 마이그레이션이 내 DB에 적용돼 있다. `.env`의 `SPRING_FLYWAY_IGNORE_MIGRATION_PATTERNS`를 쓰거나 `reset-local-db.ps1`로 스키마를 다시 만든다. |
| `Detected failed migration` | SQL이 중간에 실패했다. MySQL은 테이블 변경을 되돌리지 못한다. 개발 DB는 볼륨을 지우고 다시 만든다. `prod`는 남은 변경을 확인해 정리하고 `flyway_schema_history`의 실패 행을 지운 뒤 다시 배포한다. |
| `Found non-empty schema(s) ... without schema history table` | `prod` DB에 테이블이 이미 있다. 데이터가 필요 없으면 비우고 다시 배포한다. |
