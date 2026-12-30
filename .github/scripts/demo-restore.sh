#!/usr/bin/env bash
# EC2에서 실행. RDS를 백업한 뒤 덤프로 교체, 실패하면 백업 복원
# 사용법: demo-restore.sh <덤프 파일>
set -euo pipefail
umask 077
dump=$1
cd ~/app
env_value() { grep "^$1=" .env | cut -d= -f2- | tr -d '\r' | sed -E "s/^(['\"])(.*)\1$/\2/"; }
DB_HOST=$(env_value DB_HOST)
export MYSQL_PWD=$(env_value MYSQL_PASSWORD)
[ -n "$DB_HOST" ] && [ -s "$dump" ]
tail -n 3 "$dump" | grep -q 'Dump completed'

backup=~/rds-backup-$(date +%Y%m%d-%H%M%S).sql
docker run --rm -e MYSQL_PWD mysql:8.4 mysqldump -h "$DB_HOST" -u food_user \
  --single-transaction --no-tablespaces --set-gtid-purged=OFF food_logistics >"$backup"
tail -n 3 "$backup" | grep -q 'Dump completed'
echo "백업 $backup"

recreate="DROP DATABASE food_logistics; CREATE DATABASE food_logistics CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
load() {
  docker run --rm -e MYSQL_PWD mysql:8.4 mysql -h "$DB_HOST" -u food_user -e "$recreate" &&
    docker run --rm -i -e MYSQL_PWD mysql:8.4 mysql -h "$DB_HOST" -u food_user food_logistics <"$1"
}

# 중간에 실패해도 API 다시 시작
trap 'docker compose up -d my-server </dev/null' EXIT
docker compose stop my-server </dev/null
result=0
if load "$dump"; then
  echo "교체 완료"
else
  echo "교체 실패, 백업으로 되돌림"
  result=1
  load "$backup"
fi
docker compose up -d my-server </dev/null
trap - EXIT

for _ in $(seq 1 40); do
  if curl -sf -m 5 http://localhost:8080/api/health >/dev/null; then
    echo "API 정상"
    exit $result
  fi
  sleep 5
done
echo "API가 응답하지 않음"
exit 1
