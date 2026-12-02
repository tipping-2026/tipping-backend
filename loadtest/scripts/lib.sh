#!/usr/bin/env bash
# 공통: DB 접속 환경변수. 비밀번호는 MYSQL_PWD 환경변수로만 준다(명령줄에 쓰지 않는다).
#   DB_HOST(기본 127.0.0.1) DB_PORT(기본 3306) DB_NAME(기본 tipping) DB_USER(기본 root)
set -euo pipefail

DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-tipping}"
DB_USER="${DB_USER:-root}"
MYSQL_BIN="${MYSQL_BIN:-mysql}"

# 개발 DB(localhost:3307)에는 절대 쓰지 않는다
case "$DB_HOST:$DB_PORT" in
  localhost:3307|127.0.0.1:3307|::1:3307)
    echo "중단: $DB_HOST:$DB_PORT 는 개발 DB다. 측정용 DB를 DB_HOST/DB_PORT로 지정한다." >&2
    exit 2
    ;;
esac

run_mysql() {
  "$MYSQL_BIN" --default-character-set=utf8mb4 -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" "$DB_NAME" "$@"
}
