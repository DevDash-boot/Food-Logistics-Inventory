#!/usr/bin/env bash
# 일회용 MySQL에 시연 데이터를 만들어 덤프. RDS 변경 없음
# 사용법: demo-dump.sh <앱 소스 폴더> <덤프 파일>
set -euo pipefail
src=$1
dump=$2
box=demo-data-db
db_port=13308
app_port=18081
log=$(mktemp)
app=

cleanup() {
  [ -z "$app" ] || kill "$app" 2>/dev/null || true
  docker rm -fv $box >/dev/null 2>&1 || true
}
trap cleanup EXIT

(cd "$src" && bash ./gradlew bootJar --no-daemon -q)
jar=$(ls "$src"/build/libs/*.jar | grep -v -- '-plain\.jar$' | head -n 1)

# Git Bash의 컨테이너 경로 변환 방지
export MSYS_NO_PATHCONV=1
export MYSQL_DATABASE=food_logistics MYSQL_USER=food_user
export MYSQL_PASSWORD=$(openssl rand -hex 16) MYSQL_ROOT_PASSWORD=$(openssl rand -hex 16)
docker rm -fv $box >/dev/null 2>&1 || true
docker run -d --name $box --tmpfs /var/lib/mysql -p 127.0.0.1:$db_port:3306 \
  -e MYSQL_DATABASE -e MYSQL_USER -e MYSQL_PASSWORD -e MYSQL_ROOT_PASSWORD \
  mysql:8.4 --skip-log-bin --innodb-flush-log-at-trx-commit=0 >/dev/null
ready=
for _ in $(seq 1 60); do
  if docker exec $box sh -c 'MYSQL_PWD=$MYSQL_PASSWORD mysql -h127.0.0.1 -u$MYSQL_USER -e "select 1" $MYSQL_DATABASE' >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 2
done
[ -n "$ready" ] || { echo "DB가 준비되지 않음"; exit 1; }

# 빈 값이면 애플리케이션 기본 비밀번호 사용
[ -n "${DEMO_DATA_PASSWORD:-}" ] || unset DEMO_DATA_PASSWORD
SPRING_PROFILES_ACTIVE=local DEMO_DATA_ENABLED=true SERVER_PORT=$app_port \
  WMS_ASSISTANT_ENABLED=false WMS_ASSISTANT_RAG_ENABLED=false \
  JWT_SECRET=$(openssl rand -hex 32) \
  SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:$db_port/food_logistics?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8" \
  SPRING_DATASOURCE_USERNAME=$MYSQL_USER SPRING_DATASOURCE_PASSWORD=$MYSQL_PASSWORD \
  java -Duser.timezone=Asia/Seoul -jar "$jar" >"$log" 2>&1 &
app=$!

# 마지막으로 만드는 미구독 계정까지 대기
done_line='미구독 시연 계정 생성 완료'
ok=
for _ in $(seq 1 120); do
  if grep -a -q "$done_line" "$log"; then
    ok=1
    break
  fi
  kill -0 "$app" 2>/dev/null || break
  sleep 5
done
if [ -z "$ok" ]; then
  echo "시연 데이터 생성 실패"
  grep -a -E 'ERROR|Caused by' "$log" | tail -n 20 || true
  exit 1
fi
kill "$app" 2>/dev/null || true
wait "$app" 2>/dev/null || true
app=

docker exec $box sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysqldump -uroot --single-transaction --no-tablespaces --set-gtid-purged=OFF food_logistics' >"$dump"
tail -n 3 "$dump" | grep -q 'Dump completed'
grep -q "'demo-billing'" "$dump"
echo "덤프 완료 $(wc -c <"$dump") bytes"
