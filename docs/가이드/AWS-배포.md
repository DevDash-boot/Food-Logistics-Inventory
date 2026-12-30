# AWS 배포 — GitHub Actions·ECR·EC2와 롤백 절차

개발 서버는 **GitHub Actions가 이미지를 만들어 ECR에 올리고, EC2가 그 이미지를 받아 Docker Compose로 실행**하는 구조다. 워크플로 원본은 `.github/workflows/ci.yml`이다. 로컬 실행은 [로컬 개발 환경](로컬-개발-환경.md)을 따른다.

## 전체 흐름

```mermaid
flowchart LR
    PR[PR 생성·커밋 push] --> T[test job<br/>gradlew build]
    M[main 머지 또는 수동 실행] --> T2[test job] --> D[deploy job]
    D --> E1[ECR 로그인]
    E1 --> E2[이미지 빌드<br/>태그 = 커밋 SHA<br/>GHA 캐시 사용]
    E2 --> E3[ECR push]
    E3 --> S[EC2 SSH 접속]
    S --> S1[.env APP_TAG 변경]
    S1 --> S2[docker compose pull·up]
    S2 --> H{/api/health<br/>2분 안에 200?}
    H -- 예 --> OK[배포 성공<br/>오래된 이미지 정리]
    H -- 아니오 --> RB[이전 태그로 롤백<br/>다시 헬스체크<br/>job 실패]
```

| 이벤트 | test | deploy |
|---|---|---|
| main 대상 PR 생성·커밋 push | 실행 | 건너뜀 |
| main push(머지) | 실행 | 실행 |
| 수동 실행(`workflow_dispatch`) | 실행 | 실행(선택한 브랜치 코드로 배포) |

React 화면은 이 흐름과 별개로 `frontend`·`pages` job이 GitHub Pages에 배포한다([React 개발 가이드](React-개발-가이드.md)). 서버 테스트와 마이그레이션 검사가 모두 통과하고 서버 배포가 실패하지 않아야 올라간다. `DEPLOY_ENABLED`가 꺼져 서버 배포를 건너뛴 날에는 화면만 올라간다.

deploy는 저장소 변수 `DEPLOY_ENABLED`가 `true`일 때만 실행된다. 변수가 없거나 `false`이면 test만 돌고 deploy는 건너뛴다(skipped). EC2를 중지해 둘 때 끄고, 다시 켤 때 `true`로 바꾼다. `Settings → Secrets and variables → Actions → Variables`에서 바꾸거나 아래 명령을 쓴다.

```powershell
gh variable set DEPLOY_ENABLED --body false
gh variable set DEPLOY_ENABLED --body true
```

- 테스트는 H2로 실행되므로 `test` job에는 MySQL이 필요 없다. 대신 `migration-mysql` job이 MySQL 8.4 컨테이너에 Flyway 마이그레이션 전체를 적용하고 엔티티와 스키마가 맞는지(`prod` 프로필의 `ddl-auto: validate`) 확인한다. 이 job이 실패하면 deploy도 실행되지 않는다. 로컬에서는 MySQL을 띄우고 `SPRING_DATASOURCE_URL`·`USERNAME`·`PASSWORD`를 정한 뒤 `.\gradlew.bat mysqlMigrationTest`로 같은 검증을 할 수 있다(빈 DB 권장).
- deploy는 `concurrency`로 한 번에 하나씩만 실행된다.
- 이미지 빌드는 GitHub Actions 캐시를 사용한다. `build.gradle`이 그대로면 의존성 다운로드 레이어를 재사용해 Maven 저장소 요청 제한(429)을 피한다.

## 개발 서버 운영 시간

개발 서버 EC2는 **09:00~18:00에만 켠다.** 그 밖의 시간에는 서버 API를 쓸 수 없다. 콘솔에서는 **인스턴스 중지(Stop)** 를 사용한다. 종료(Terminate)는 서버가 삭제되므로 누르지 않는다. 중지해도 DB 데이터와 `~/app` 설정은 남고, 디스크(EBS)와 탄력적 IP 요금은 계속 나온다.

### 끌 때

1. `Actions`에서 실행 중인 배포가 없는지 확인한다.
2. 자동 배포를 끄고 인스턴스를 중지한다.

   ```powershell
   gh variable set DEPLOY_ENABLED --body false
   ```

### 켤 때

1. 인스턴스를 시작한다.
2. 탄력적 IP가 없으면 퍼블릭 IP가 바뀐다. `EC2_HOST`를 갱신하고 팀에 새 주소를 알린다.

   ```powershell
   gh secret set EC2_HOST --body "<EC2_IP>"
   ```

3. 1~2분 뒤 상태를 확인한다. 컨테이너는 `restart: unless-stopped`라 서버가 켜지면 다시 뜬다. 응답이 없으면 EC2에서 `cd ~/app && docker compose up -d`를 실행한다.

   ```powershell
   curl.exe http://<EC2_IP>:8080/api/health
   ```

4. 자동 배포를 켠다.

   ```powershell
   gh variable set DEPLOY_ENABLED --body true
   ```

5. 꺼져 있는 동안 `main`에 병합한 코드가 있으면 직접 배포한다.

   ```powershell
   gh workflow run ci.yml --ref main
   ```

## 문서에 나오는 값과 주인

AWS 리소스(ECR·EC2·IAM)는 모두 **팀장 AWS 계정 하나**에 있다. 팀원 개인 AWS 계정은 쓰지 않는다. 문서의 `<...>`는 아래 값으로 바꿔 읽는다.

| 자리표시자 | 누구의 값 | 어디서 확인 | 누가 쓰나 |
|---|---|---|---|
| `<계정ID>` | 팀장 AWS 계정의 12자리 ID | AWS 콘솔 오른쪽 위 계정 메뉴, ECR 저장소 URI 앞자리, EC2에서 `aws sts get-caller-identity --query Account --output text` | EC2 `compose.yaml`의 `image:`, ECR 로그인 명령. `ci.yml`에는 넣지 않는다 |
| `<리전>` | 팀 공통 | `ap-southeast-2` 고정 | 모든 AWS 명령 |
| `<EC2_IP>` | 팀장 계정의 개발 서버 EC2 퍼블릭 IP(탄력적 IP) | EC2 콘솔 인스턴스 상세, 서버에서 `curl -s http://checkip.amazonaws.com` | 팀장이 팀원에게 공유. GitHub Secret `EC2_HOST`와 같은 값 |
| `<서버용 비밀번호>`, `<서버용 root 비밀번호>` | 개발 서버 MySQL 비밀번호. 팀장이 정한다 | EC2 `~/app/.env`에만 있다 | 서버 관리자. 문서·채팅·저장소에 적지 않는다 |
| `<공개키 한 줄>` | **각 팀원 본인**의 공개키 | 팀원 PC에서 `Get-Content $HOME\.ssh\food-logistics-ec2.pub` | 팀원이 팀장에게 보내고, 팀장이 EC2에 등록 |
| `<팀원 이름>` | 그 공개키를 보낸 팀원 | 팀장이 붙이는 메모 | 나중에 그 줄을 찾아 지우는 용도 |
| `<돌아갈_커밋SHA>` | 팀 공통(저장소 커밋) | Actions 성공 run의 커밋, ECR 이미지 태그 목록 | 수동 롤백하는 사람 |
| `<테스트브랜치>` | 롤백을 검증하는 사람이 만든 브랜치 | 본인이 정한 이름 | 롤백 검증하는 사람 |

| 비밀 값 | 누구의 값 | 보관 위치 |
|---|---|---|
| AWS 액세스 키·비밀 액세스 키 | 팀장 계정에 만든 GitHub 배포용 IAM 사용자 | GitHub Secrets만 |
| EC2 키 페어 `.pem` | 팀장 계정의 EC2 키 페어. 팀장만 가진다 | 팀장 PC, GitHub Secret `EC2_SSH_KEY` |
| 팀원 개인키(`food-logistics-ec2`, 확장자 없음) | 각 팀원 | 그 팀원 PC에만. 누구에게도 보내지 않는다 |
| JWT 시크릿(`JWT_SECRET`) | 팀장이 정한다. `openssl rand -base64 48` 같은 긴 랜덤 값을 쓴다 | EC2 `~/app/.env`에만 있다 |

## GitHub Secrets

`Settings → Secrets and variables → Actions → Secrets`에 등록한다. 값은 문서·이슈·PR에 적지 않는다.

| 이름 | 값 |
|---|---|
| `AWS_ACCESS_KEY_ID` | ECR push용 IAM 사용자 액세스 키 |
| `AWS_SECRET_ACCESS_KEY` | 위 사용자의 비밀 액세스 키 |
| `EC2_HOST` | EC2 퍼블릭 IP(탄력적 IP를 쓰면 바뀌지 않음) |
| `EC2_SSH_KEY` | EC2 키 페어 `.pem` 파일 내용 전체 |

ECR 레지스트리 주소(`<계정ID>.dkr.ecr.<리전>.amazonaws.com`)는 ECR 로그인 단계 출력에서 자동으로 받으므로 저장소에 적지 않는다.

## AWS 준비

| 대상 | 설정 |
|---|---|
| ECR | 리전 `ap-southeast-2`, 저장소 `food-logistics-server` |
| IAM 사용자(GitHub용) | ECR push 권한(예: `AmazonEC2ContainerRegistryPowerUser`) |
| EC2 IAM 역할 | ECR pull 권한(예: `AmazonEC2ContainerRegistryReadOnly`). 콘솔 `작업 → 보안 → IAM 역할 수정`에서 연결 |
| 보안 그룹 인바운드 | 22(SSH, GitHub 러너 IP가 고정되지 않음), 8080(API), 80·443([HTTPS](#https와-cors-설정)). MySQL 3306은 열지 않는다 |

탄력적 IP를 연결하면 `EC2_HOST`만 새 IP로 바꾸면 된다. 서버 안의 설정은 다시 할 필요가 없다. 연결하지 않은 탄력적 IP도 요금이 나오므로 인스턴스를 지우면 함께 릴리스한다.

## EC2 준비 (처음 한 번)

모든 명령은 EC2에 `ubuntu` 사용자로 SSH 접속해서 실행한다. `sudo su`로 root가 된 상태에서 만들면 `/root/app`에 생겨 배포가 실패한다.

1. Docker와 compose 플러그인을 Docker 공식 apt 저장소로 설치한다(`docker-ce`, `docker-compose-plugin`). `aws` CLI도 필요하다.
2. `ubuntu` 사용자를 docker 그룹에 넣고 다시 접속한다. 배포 스크립트는 `sudo` 없이 `docker`를 실행한다.

   ```bash
   sudo usermod -aG docker ubuntu
   ```

3. ECR 로그인을 확인한다. `Login Succeeded`가 나오면 EC2 IAM 역할이 정상이다.

   ```bash
   aws ecr get-login-password --region ap-southeast-2 \
     | docker login --username AWS --password-stdin <계정ID>.dkr.ecr.ap-southeast-2.amazonaws.com
   ```

4. `~/app/compose.yaml`을 만든다. 서비스 이름 `my-server`는 `ci.yml`의 `docker compose pull my-server`와 같아야 한다.

   ```yaml
   services:
     my-server:
       image: <계정ID>.dkr.ecr.ap-southeast-2.amazonaws.com/food-logistics-server:${APP_TAG}
       restart: unless-stopped
       environment:
         SPRING_PROFILES_ACTIVE: ${SPRING_PROFILES_ACTIVE}
         SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/${MYSQL_DATABASE}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
         SPRING_DATASOURCE_USERNAME: ${MYSQL_USER}
         SPRING_DATASOURCE_PASSWORD: ${MYSQL_PASSWORD}
         JWT_SECRET: ${JWT_SECRET}
       depends_on:
         mysql:
           condition: service_healthy
       ports:
         - "8080:8080"

     mysql:
       image: mysql:8.4
       restart: unless-stopped
       environment:
         MYSQL_DATABASE: ${MYSQL_DATABASE}
         MYSQL_USER: ${MYSQL_USER}
         MYSQL_PASSWORD: ${MYSQL_PASSWORD}
         MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD}
       volumes:
         - mysql_data:/var/lib/mysql
       healthcheck:
         test: ["CMD-SHELL", "mysqladmin ping -h localhost -u root -p$${MYSQL_ROOT_PASSWORD} --silent"]
         interval: 5s
         timeout: 5s
         retries: 20

   volumes:
     mysql_data:
   ```

5. `~/app/.env`를 만들고 `chmod 600 .env`로 권한을 좁힌다. `APP_TAG=` 줄이 반드시 있어야 한다. 배포 스크립트가 이 줄의 값만 바꾼다.

   ```
   APP_TAG=latest
   SPRING_PROFILES_ACTIVE=prod
   MYSQL_DATABASE=food_logistics
   MYSQL_USER=food_user
   MYSQL_PASSWORD=<서버용 비밀번호>
   MYSQL_ROOT_PASSWORD=<서버용 root 비밀번호>
   JWT_SECRET=<서버용 JWT 시크릿>
   ```

   > 주의: `JWT_SECRET`을 바꾸면 기존 로그인 토큰이 모두 무효가 된다. 값을 바꾼 뒤에는 사용자에게 다시 로그인하라고 안내한다.

6. 확인 후 MySQL만 먼저 띄운다. 앱은 첫 배포 때 실행된다. 테이블은 앱이 뜰 때 [Flyway](Flyway-마이그레이션.md)가 만들므로 DB는 비워 둔다.

   ```bash
   cd ~/app
   docker compose config | grep image
   docker compose up -d mysql
   ```

7. 메모리 1GB 인스턴스라면 2GB swap을 추가한다. MySQL과 Spring을 함께 실행하면 메모리가 부족할 수 있다.

## HTTPS와 CORS 설정

GitHub Pages의 React 화면은 HTTPS라 API 서버에도 HTTPS가 필요하다. Caddy가 `<도메인>`의 인증서를 받아 앱(`my-server:8080`)으로 넘긴다. `<도메인>`은 EC2 IP를 가리키는 주소이며, 지금 값은 `ci.yml`의 `VITE_API_BASE_URL`에 있다.

1. 보안 그룹 인바운드에 TCP 80, 443을 `0.0.0.0/0`으로 추가한다. 80은 인증서 발급에 필요하다.
2. `~/app/compose.override.yaml`을 만든다. Docker Compose가 `compose.yaml`과 자동으로 합쳐 읽으므로 기존 파일과 `.env`는 고치지 않는다.

   ```yaml
   services:
     my-server:
       environment:
         CORS_ALLOWED_ORIGINS: https://devdash-boot.github.io

     caddy:
       image: caddy:2
       restart: unless-stopped
       command: caddy reverse-proxy --from <도메인> --to my-server:8080
       ports:
         - "80:80"
         - "443:443"
       volumes:
         - caddy_data:/data

   volumes:
     caddy_data:
   ```

3. `docker compose up -d`로 적용하고 `https://<도메인>/api/health`를 확인한다. 실패하면 `docker compose logs --tail 30 caddy`를 본다.

- `CORS_ALLOWED_ORIGINS`에는 경로와 끝의 `/`를 넣지 않는다.
- 되돌리려면 `rm compose.override.yaml && docker compose up -d --remove-orphans`를 실행한다.
- React 빌드의 API 주소는 `ci.yml`의 `frontend` job에서 정한다. 도메인이 바뀌면 그 값과 `--from`을 함께 바꾸고 `main`에 병합한다.
- 배포 화면이 공개되면 API 주소도 알려진다. 조직 가입 API는 인증 없이 열려 있다.

## RDS로 전환 (선택)

개발 서버의 DB를 EC2 안의 Docker MySQL 대신 관리형 DB(RDS MySQL)로 옮기는 절차다. 팀 논의로 정하는 선택 항목이며, 전환하지 않아도 위 구성으로 배포된다. 전환하면 앱 코드는 바뀌지 않는다. `prod` 프로필이 `SPRING_DATASOURCE_*` 환경 변수를 받기 때문에 서버의 `compose.yaml`과 `.env`만 바뀐다.

### RDS 준비

콘솔에서 만든다. 마스터 암호는 콘솔에 직접 입력하고 문서·채팅·저장소에 적지 않는다.

| 항목 | 값 |
|---|---|
| 엔진·버전 | MySQL 8.4 (EC2의 `mysql:8.4` 컨테이너와 같은 메이저 버전) |
| 템플릿·배포 | 프리티어, 단일 AZ |
| 인스턴스 | `db.t4g.micro`, gp2 20GB, 스토리지 자동 조정 끔 |
| 식별자·사용자 | `food-logistics-db`, 마스터 사용자 `food_user` |
| 초기 DB 이름 | `food_logistics` |
| 연결 | 컴퓨팅 리소스 "EC2에 연결"로 실행 중인 EC2를 고른다. 보안 그룹이 EC2↔RDS 사이만 3306을 열도록 자동 설정된다 |
| 보호 | 암호화 켬, 자동 백업 켬(보존 1일), 삭제 방지 켬 |

- RDS 보안 그룹의 3306은 EC2 보안 그룹에서 오는 연결만 허용한다. `0.0.0.0/0`으로 열지 않는다. "퍼블릭 액세스"도 끈다.
- 마이그레이션 SQL은 MySQL 기준이다. CI의 `migration-mysql` job이 `mysql:8.4`로 적용을 확인하므로, 전환 전에 이 job이 통과한 `main`을 배포해 둔다.

### 서버 설정 바꾸기

바꾸기 전에 지금 파일을 백업한다.

```bash
cd ~/app
cp compose.yaml compose.yaml.docker-mysql
cp .env .env.docker-mysql
```

`~/app/compose.yaml`에서 `mysql` 서비스, `depends_on`, `volumes`를 빼고 접속 주소만 RDS로 바꾼다. 서비스 이름 `my-server`는 그대로 둔다.

```yaml
services:
  my-server:
    image: <계정ID>.dkr.ecr.ap-southeast-2.amazonaws.com/food-logistics-server:${APP_TAG}
    restart: unless-stopped
    environment:
      SPRING_PROFILES_ACTIVE: ${SPRING_PROFILES_ACTIVE}
      SPRING_DATASOURCE_URL: jdbc:mysql://${DB_HOST}:3306/${MYSQL_DATABASE}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
      SPRING_DATASOURCE_USERNAME: ${MYSQL_USER}
      SPRING_DATASOURCE_PASSWORD: ${MYSQL_PASSWORD}
      JWT_SECRET: ${JWT_SECRET}
    ports:
      - "8080:8080"
```

`~/app/.env`에는 `DB_HOST`를 추가하고 `MYSQL_*`를 RDS 값으로 바꾼다. `APP_TAG=` 줄은 지우지 않는다. 배포 스크립트가 이 줄을 읽고 바꾼다.

```
DB_HOST=food-logistics-db.<식별자>.ap-southeast-2.rds.amazonaws.com
MYSQL_DATABASE=food_logistics
MYSQL_USER=food_user
MYSQL_PASSWORD=<RDS 마스터 암호>
```

`MYSQL_ROOT_PASSWORD`는 RDS에서 쓰지 않는다.

### 전환 순서

1. 위 백업을 만든다.
2. EC2에서 RDS에 접속되는지 확인한다.

   ```bash
   docker run --rm -it mysql:8.4 mysql -h <RDS 엔드포인트> -u food_user -p food_logistics -e "select version()"
   ```

3. 데이터를 옮길지 정한다.
   - 개발 서버 데이터가 없어도 되면 옮기지 않는다. 앱이 처음 뜰 때 Flyway가 RDS에 테이블을 처음부터 만든다. 가장 쉽다.
   - 옮겨야 하면 전환 전에 덤프를 만들어 RDS에 복원한다. 복원한 DB는 Flyway 이력(`flyway_schema_history`)까지 같이 들어가야 한다.

     ```bash
     docker compose exec mysql mysqldump -u root -p --single-transaction food_logistics > food_logistics.sql
     docker run --rm -i mysql:8.4 mysql -h <RDS 엔드포인트> -u food_user -p food_logistics < food_logistics.sql
     ```

4. `compose.yaml`과 `.env`를 바꾸고 앱만 다시 띄운다.

   ```bash
   docker compose stop mysql
   docker compose up -d --remove-orphans
   ```

   `docker compose down -v`는 쓰지 않는다. 옛 MySQL 볼륨(`mysql_data`)은 롤백용으로 남겨 둔다.

5. [배포 확인](#배포-확인)과 같이 `/api/health`, `profile is active`, 마이그레이션 적용 로그를 확인한다. 로그인과 목록 조회도 한 번씩 해 본다.

### 전환 롤백

문제가 있으면 백업한 파일로 되돌린다. 옛 MySQL 볼륨이 남아 있으므로 그 시점 데이터로 돌아간다. 전환 뒤 RDS에만 쌓인 데이터는 돌아가지 않는다.

```bash
cd ~/app
cp compose.yaml.docker-mysql compose.yaml
cp .env.docker-mysql .env
docker compose up -d
```

`.env.docker-mysql`에는 롤백 때 쓸 `APP_TAG`가 전환 시점 값으로 들어 있다. 배포가 그 사이에 있었다면 `APP_TAG`는 현재 값으로 다시 맞춘다.

### 전환 뒤 달라지는 점

- 배포 스크립트(`ci.yml`)는 `.env`의 `APP_TAG`와 `my-server`만 건드리므로 바꿀 것이 없다.
- 문서의 "서버에서 지킬 것"에 있는 `docker compose exec mysql ...` 명령은 쓸 수 없다. DB 확인은 위 2번의 `mysql` 클라이언트 컨테이너로 한다.
- RDS는 EC2와 별도로 요금이 나온다. 개발 서버를 09:00~18:00에만 켜도 RDS는 계속 켜져 있다. RDS도 중지할 수 있지만 7일이 지나면 자동으로 다시 시작된다.
- 시간대는 접속 주소의 `serverTimezone=Asia/Seoul`로 맞춘다. 전환 뒤 `createdAt` 같은 시각이 9시간 어긋나지 않는지 확인한다.

## 배포 실행

- **자동**: PR이 main에 머지되면 deploy가 실행된다.
- **수동**: GitHub `Actions → ci → Run workflow`에서 브랜치를 고르거나, 로컬에서 실행한다.

  ```powershell
  gh workflow run ci.yml --ref main
  gh run watch
  ```

  main이 아닌 브랜치를 배포하면 main에 없는 코드가 서버에 올라간다. 다음 main 배포 때 덮어써진다.

## 시연 데이터 교체

시연 데이터의 날짜는 만든 날 기준이라, 시연하는 날 다시 만든다. **RDS의 기존 데이터는 모두 지워진다.**

1. EC2를 켠다.
2. GitHub `Actions → demo-data → Run workflow`에서 브랜치 `main`을 고르고 확인란을 체크한 뒤 실행한다.

   ```powershell
   gh workflow run demo-data.yml --ref main -f confirm=true
   gh run watch
   ```

- 서버에 배포된 버전(`APP_TAG`)으로 일회용 MySQL에 데이터를 만든 뒤, RDS를 백업하고 교체한다. 교체하는 동안 API가 잠시 멈춘다.
- 백업은 EC2의 `~/rds-backup-<시각>.sql`에 남는다. 교체에 실패하면 백업으로 되돌리고 실행이 실패로 표시된다.
- 배포와 같은 실행 그룹이라 동시에 돌지 않는다. 대기 중인 실행은 하나만 남으므로, 실행이 끝난 뒤 머지한다.
- 시연 계정 비밀번호는 Secrets의 `DEMO_DATA_PASSWORD`를 쓰고, 없으면 애플리케이션 기본값을 쓴다.

## 배포 확인

```bash
# 외부(브라우저)
http://<EC2_IP>:8080/api/health

# EC2 안
cd ~/app && docker compose ps
docker compose logs --tail 100 my-server
docker compose logs my-server | grep "profile is active"   # prod인지 확인
```

정상 응답은 `{"data":{"status":"UP"},"message":"성공","timestamp":"..."}`이다. 배포 job의 헬스체크는 EC2 안(`localhost`)에서 하므로, 외부에서만 안 열리면 보안 그룹 8080 포트를 확인한다.

## 팀원 접속 방법

### API 사용

`http://<EC2_IP>:8080`을 팀 안에서만 공유한다. 보안 그룹에서 8080이 열려 있어 브라우저·Postman으로 바로 호출할 수 있다.

- `/api/**`는 로그인이 필요하고 출고·출고처·반품 변경은 역할을 검사한다(#13). 입고·재고 등 이후에 추가하는 변경 API는 규칙을 넣기 전까지 로그인한 모든 사용자가 호출할 수 있다. 조직 가입 API는 인증 없이 열려 있으므로 주소를 외부에 공개하지 않는다.
- 서버는 `prod` 프로필이라 Swagger UI가 열리지 않는다. API 목록은 로컬 Swagger나 [API 명세](../설계/API-명세.md)를 본다.
- 서버 `.env`에 `SPRING_PROFILES_ACTIVE=prod`가 빠지면 앱이 기동하지 않는다. 운영 jar에는 H2가 없어서 프로필 없이 뜨면 `Failed to configure a DataSource`로 실패한다. 배포 후 `docker compose logs my-server | grep "profile is active"`로 `prod`인지 확인한다. (로컬 IDE 실행만 기본 프로필에서 H2로 뜬다. 로컬 실행은 `local` 프로필을 쓴다.)

### SSH 접속 (팀원별 키 등록)

`.pem` 파일은 공유하지 않는다. 키가 새면 서버 전체가 노출되고, 한 사람만 막을 수 없으며, 같은 키를 쓰는 GitHub Actions 배포(`EC2_SSH_KEY`)까지 바꿔야 한다. 대신 팀원마다 자기 키를 등록한다.

1. 팀원이 자기 PC에서 키를 만든다.

   ```powershell
   ssh-keygen -t ed25519 -f $HOME\.ssh\food-logistics-ec2
   ```

2. 팀원은 공개키 파일(`food-logistics-ec2.pub`)의 내용 한 줄만 서버 관리자에게 보낸다. 확장자가 없는 개인키는 절대 보내지 않는다.
3. 서버 관리자가 EC2에서 공개키를 추가한다. 줄 끝 주석으로 누구 키인지 남긴다.

   ```bash
   echo "<공개키 한 줄> <팀원 이름>" >> ~/.ssh/authorized_keys
   ```

4. 팀원이 자기 키로 접속한다.

   ```powershell
   ssh -i $HOME\.ssh\food-logistics-ec2 ubuntu@<EC2_IP>
   ```

5. 팀원이 빠지면 `~/.ssh/authorized_keys`에서 그 줄만 지운다. 첫 줄(EC2 키 페어)은 지우지 않는다. 지우면 GitHub Actions 배포가 실패한다.

키 없이 AWS 콘솔에서 접속하려면 Session Manager를 쓸 수 있다. 팀원 IAM 사용자와 EC2 역할에 SSM 권한(`AmazonSSMManagedInstanceCore`)을 붙여야 하므로 필요할 때 따로 설정한다.

### 서버에서 지킬 것

- 모두 `ubuntu` 사용자를 함께 쓴다. `~/app/compose.yaml`·`.env`를 바꾸면 다음 배포에 바로 반영되므로 바꾸기 전에 팀에 알린다.
- `.env`의 `APP_TAG`는 배포 스크립트가 관리한다. 롤백 외에는 손으로 바꾸지 않는다.
- `docker compose down -v`는 MySQL 데이터 볼륨까지 지운다. 개발 서버 데이터가 모두 사라지므로 쓰지 않는다.
- MySQL 3306은 외부에 열지 않는다. DB는 서버 안에서 확인한다.

  ```bash
  cd ~/app
  docker compose exec mysql mysql -u food_user -p food_logistics
  ```

- 앱 로그는 `docker compose logs --tail 100 -f my-server`로 본다.

## 롤백 절차

### 자동 롤백

배포 스크립트는 바꾸기 전 `APP_TAG`를 기억해 둔다. 새 버전의 컨테이너가 시작되지 않거나 약 2분 안에 `/api/health` 200을 주지 않으면 이전 태그로 되돌려 다시 띄우고, 이전 버전도 정상인지 같은 방법으로 확인한다. 롤백에 성공해도 배포는 실패한 것이므로 job은 항상 실패로 표시한다.

| Actions 로그 | 서버 상태와 할 일 |
|---|---|
| `롤백 성공: ...` | 이전 버전으로 서비스 중. 실패 원인을 고쳐 다시 배포한다 |
| `롤백 실패: ...` | 이전 버전도 응답하지 않음. 바로 서버에 접속해 확인한다 |
| `되돌릴 이전 버전이 없어 롤백하지 않음` | 첫 배포이거나 `.env`에 `APP_TAG`가 없었거나, 이미 떠 있던 것과 같은 커밋을 다시 배포함. 원인을 고쳐 다시 배포한다 |

실패한 버전의 앱 로그 마지막 500줄은 되돌리기 전에 EC2의 `~/app/last-failed-deploy.log`에 저장한다. 다음에 또 실패하면 덮어쓴다. 저장소가 공개라 Actions 로그에는 앱 로그를 출력하지 않는다.

```bash
less ~/app/last-failed-deploy.log
```

### 수동 롤백 (헬스체크는 통과했지만 기능에 문제가 있을 때)

1. **이전 성공 run 재실행(권장)**: `Actions → ci`에서 문제가 없던 시점의 성공한 run을 열고 `Re-run all jobs`를 누른다. 그 run의 커밋으로 다시 배포된다.
2. **EC2에서 직접 태그 변경**: GitHub을 쓸 수 없을 때 사용한다.

   ```bash
   cd ~/app
   aws ecr describe-images --repository-name food-logistics-server --region ap-southeast-2 \
     --query 'reverse(sort_by(imageDetails,&imagePushedAt))[*].[imageTags[0],imagePushedAt]' --output table
   sed -i "s/^APP_TAG=.*/APP_TAG=<돌아갈_커밋SHA>/" .env
   docker compose up -d
   curl -s http://localhost:8080/api/health
   ```

   서버에 그 이미지가 없으면 `up -d`가 ECR에서 받는다. ECR 로그인이 만료되었으면 EC2 준비 3번의 로그인을 먼저 한다.

3. 서버만 되돌린 상태이므로, 문제 커밋을 `git revert`한 PR을 머지해 main도 되돌린다. 그렇지 않으면 다음 배포에서 다시 올라간다.

### 롤백 검증 방법

일부러 응답하지 않는 버전을 배포해 직전 버전으로 돌아오는지 확인한다. main은 바꾸지 않는다. **시험하는 동안 서버가 2~4분 정도 멈추므로** 팀에 먼저 알린다.

**시작하기 전에**

1. 서버가 켜져 있고 `EC2_HOST`가 지금 퍼블릭 IP와 같은지 확인한다([켤 때](#켤-때)). 다르면 배포 단계가 SSH 연결 시간 초과로 끝나 롤백까지 가지 않는다.
2. main의 최신 버전을 먼저 정상 배포하고 로그에서 `배포 성공`을 확인한다. 서버에 적용하지 않은 마이그레이션이 남은 채 시험하면, DB만 바뀌고 앱은 옛 버전으로 돌아간다.
3. EC2에서 지금 태그를 적어 둔다.

   ```bash
   grep '^APP_TAG=' ~/app/.env
   ```

**시험**

1. 최신 main에서 테스트용 브랜치를 만든다.

   ```powershell
   git fetch origin
   git switch -c <테스트브랜치> origin/main
   ```

2. `application-prod.yaml`의 `server.port`를 `9999`로 바꿔 커밋하고 push한다. 서버는 `prod` 프로필이라 다른 프로필 파일을 바꾸면 반영되지 않는다. 앱은 뜨지만 8080에서 응답하지 않는다. PR은 만들지 않는다.
3. 테스트용 브랜치를 배포한다. 화면(Pages)은 main에서만 배포되므로 바뀌지 않는다.

   ```powershell
   gh workflow run ci.yml --ref <테스트브랜치>
   ```

4. 결과를 확인한다. `test` 같은 앞 단계에서 실패했으면 배포까지 가지 않은 것이라 롤백을 확인한 것이 아니다.

   | 확인할 것 | 정상 결과 |
   |---|---|
   | Actions의 `deploy` | 실패로 표시(롤백에 성공해도 실패가 맞다) |
   | 배포 로그 | `롤백 성공: <이전 태그>` |
   | EC2 `.env`의 `APP_TAG` | 시작하기 전에 적어 둔 값과 같음 |
   | `~/app/last-failed-deploy.log` | 방금 시각으로 생김 |
   | `/api/health` | 시험 중에는 끊기고, 롤백이 끝나면 `UP` |

5. 테스트용 브랜치는 병합하지 않고 로컬과 원격에서 지운다.

로그에 `롤백 실패`가 나오면 [수동 롤백](#수동-롤백-헬스체크는-통과했지만-기능에-문제가-있을-때) 2번처럼 적어 둔 태그로 직접 되돌린다. `docker compose down -v`는 DB 데이터까지 지우므로 쓰지 않는다.

### 한계

- DB 스키마는 되돌리지 않는다. 배포할 때 [Flyway](Flyway-마이그레이션.md)가 적용한 변경은 롤백 후에도 남는다. 컬럼 이름 변경·삭제처럼 이전 이미지가 못 읽는 변경은 롤백으로 복구되지 않는다.
- 롤백 가능한 범위는 ECR에 남아 있는 태그까지다. ECR 수명 주기 정책을 걸면 그 보관 개수 안에서만 되돌릴 수 있다.
- 첫 배포에서 실패하면 되돌아갈 이전 이미지가 없어 롤백하지 않는다.

## 자주 막히는 상황

| 증상 | 원인과 조치 |
|---|---|
| 이미지 빌드에서 `Received status code 429 from server: Too Many Requests` | Maven 저장소 요청 제한. 실패한 job을 다시 실행한다. 캐시가 쌓이면 거의 발생하지 않는다 |
| EC2에서 ECR 로그인 `400 Bad Request` | 레지스트리 주소의 계정 ID가 실제와 다름(예시 숫자 사용 등). `aws sts get-caller-identity --query Account --output text`로 확인 |
| ECR 로그인 `Unable to locate credentials`·`AccessDenied` | EC2에 IAM 역할이 없거나 ECR 읽기 권한이 없음 |
| 배포 단계 `cd: /home/ubuntu/app: No such file or directory` | `~/app`이 없거나 다른 사용자(root)·다른 서버에 만듦. `ubuntu` 사용자로 다시 만들고 `EC2_HOST`가 그 서버 IP인지 확인 |
| `permission denied while trying to connect to the Docker daemon` | `ubuntu`가 docker 그룹에 없음. EC2 준비 2번 후 다시 접속 |
| 배포 단계 `dial tcp ...:22: i/o timeout` | 서버가 꺼져 있거나, 재시작으로 퍼블릭 IP가 바뀌어 `EC2_HOST`와 다르거나, 보안 그룹에서 22번 포트가 막힘. [켤 때](#켤-때) 순서로 확인하고 다시 배포한다 |
| 외부에서 `/api/health` 연결 거부 | 앱 컨테이너가 없거나(배포 전) 보안 그룹 8080이 닫힘 |
| 인증 도입 후 배포마다 롤백 | `/api/health`가 인증에 막힘. `SecurityConfig`에서 허용 경로로 둔다 |

자세한 기록은 [트러블슈팅](트러블슈팅.md)에 남긴다.
