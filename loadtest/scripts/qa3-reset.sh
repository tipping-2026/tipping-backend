#!/usr/bin/env bash
# QA-3 전용 테스트 환경의 두 번째 회차부터 쓴다. 가짜 PG 원장은 전체 초기화된다.
source "$(dirname "$0")/qa3-lib.sh"
need_pg
need_tool curl

if [[ -n "${REDIS_HOST:-}" ]]; then
  REDIS_PORT="${REDIS_PORT:-6379}"
  case "$REDIS_HOST:$REDIS_PORT" in
    localhost:6380|127.0.0.1:6380|::1:6380)
      echo "중단: 개발 Redis(6380)는 건드리지 않는다" >&2
      exit 2 ;;
  esac
  need_tool redis-cli
fi

match="SELECT id FROM group_buy WHERE name LIKE '[loadtest] qa3%'"
ids=$(run_mysql --batch --skip-column-names -e "$match" | tr -d '\r')
if [[ -n "$ids" ]]; then
  groups_csv=$(echo "$ids" | paste -sd, -)
  [[ "$groups_csv" =~ ^[0-9]+(,[0-9]+)*$ ]] || { echo "QA-3 공구 ID를 확인하지 못했다" >&2; exit 2; }
  for queue_table in waiting_queue queue_seat; do
    if [[ $(sql_value "SELECT COUNT(*) FROM information_schema.tables
                       WHERE table_schema = DATABASE() AND table_name = '$queue_table'" | tr -d '\r') == 1 ]]; then
      run_mysql -e "DELETE FROM $queue_table WHERE group_buy_id IN ($groups_csv)"
    fi
  done
  run_mysql <<SQL
START TRANSACTION;
DELETE FROM payment_job WHERE participation_id IN (SELECT id FROM participation WHERE group_buy_id IN ($groups_csv));
DELETE FROM follow_up_record WHERE participation_id IN (SELECT id FROM participation WHERE group_buy_id IN ($groups_csv));
DELETE FROM participation WHERE group_buy_id IN ($groups_csv);
DELETE FROM open_alert_subscription WHERE group_buy_id IN ($groups_csv);
DELETE FROM group_buy WHERE id IN ($groups_csv);
DELETE FROM notification WHERE account_id IN (SELECT id FROM account WHERE email LIKE 'load%@tipping.dev');
COMMIT;
SQL
  if [[ -n "${REDIS_HOST:-}" ]]; then
    while IFS= read -r id; do
      redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" DEL \
        "groupbuy:$id:queue" "groupbuy:$id:waiting" "groupbuy:$id:admitted" "groupbuy:$id:seq" "groupbuy:$id:seats" >/dev/null
      redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" SREM groupbuy:admit-pending "$id" >/dev/null
    done <<< "$ids"
  fi
fi

curl -fsS --max-time 10 -X POST "$PG_URL/pg/admin/reset" >/dev/null
curl -fsS --max-time 10 -X POST "$PG_URL/pg/admin/faults/reset" >/dev/null
rm -f "$SEED_ENV"
echo "QA-3 리셋 완료 (DB $DB_HOST:$DB_PORT/$DB_NAME). 앱이 PG 정상 상태를 확인할 때까지 기다린 뒤 시드한다."
