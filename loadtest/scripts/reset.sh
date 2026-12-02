#!/usr/bin/env bash
# 측정 데이터 리셋: 이름이 '[loadtest]'로 시작하는 공구와 그 참여·결제 작업·후처리 기록, DB 대기열 행, (선택) Redis 키를 지운다.
# 계정(시드)과 개발 데이터는 건드리지 않는다. 개발 DB(localhost:3307)는 거부한다.
# 사용: DB_HOST=... DB_PORT=... MYSQL_PWD=... [REDIS_HOST=... REDIS_PORT=6379] loadtest/scripts/reset.sh
source "$(dirname "$0")/lib.sh"

run_mysql <<'SQL'
DELETE FROM payment_job WHERE participation_id IN (SELECT id FROM participation WHERE group_buy_id IN (SELECT id FROM group_buy WHERE name LIKE '[loadtest]%'));
DELETE FROM follow_up_record WHERE participation_id IN (SELECT id FROM participation WHERE group_buy_id IN (SELECT id FROM group_buy WHERE name LIKE '[loadtest]%'));
DELETE FROM participation WHERE group_buy_id IN (SELECT id FROM group_buy WHERE name LIKE '[loadtest]%');
DELETE FROM group_buy WHERE name LIKE '[loadtest]%';
SQL
# DB 대기열 테이블(있을 때만). 공구가 지워졌으므로 고아 행을 지운다.
run_mysql --force <<'SQL' 2>/dev/null || true
DELETE FROM waiting_queue WHERE group_buy_id NOT IN (SELECT id FROM group_buy);
DELETE FROM queue_seat WHERE group_buy_id NOT IN (SELECT id FROM group_buy);
SQL

if [[ -n "${REDIS_HOST:-}" ]]; then
  REDIS_PORT="${REDIS_PORT:-6379}"
  case "$REDIS_HOST:$REDIS_PORT" in
    localhost:6380|127.0.0.1:6380) echo "중단: 개발 Redis(6380)는 건드리지 않는다" >&2; exit 2 ;;
  esac
  redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" --scan --pattern 'groupbuy:*' | xargs -r -n 100 redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" del >/dev/null
  echo "Redis groupbuy:* 키를 지웠다"
fi
echo "리셋 완료 (DB $DB_HOST:$DB_PORT/$DB_NAME)"
