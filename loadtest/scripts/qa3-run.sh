#!/usr/bin/env bash
# qa3-seed.sh 뒤에 측정 DB와 전용 가짜 PG를 대상으로 실행한다.
source "$(dirname "$0")/qa3-lib.sh"
need_pg
need_tool jq
need_tool curl
: "${PG_SHARED_SECRET:?PG_SHARED_SECRET 환경변수가 필요하다}"
: "${BASE_URL:?측정 대상 앱의 BASE_URL 환경변수가 필요하다}"
testid="${1:?회차 ID를 입력한다 (예: qa3-1)}"
[[ "$testid" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo "회차 ID는 영문·숫자·하이픈·밑줄만 허용한다" >&2; exit 2; }
[[ -s "$SEED_ENV" ]] || { echo "먼저 qa3-seed.sh를 실행한다" >&2; exit 2; }
source "$SEED_ENV"
run_dir="$RESULTS_DIR/$testid"
mkdir "$run_dir"
log="$run_dir/k6.log"
token_file="${TOKENS_FILE:-$LT_DIR/tokens.txt}"
[[ -s "$token_file" ]] || { echo "토큰 파일이 없다: $token_file" >&2; exit 2; }
read -r -a k6_command <<< "$K6_CMD"
need_tool "${k6_command[0]}"
export PRE_S="${PRE_S:-30}" SLOW_S="${SLOW_S:-60}" DROP_S="${DROP_S:-120}"
export PAY_USERS="${PAY_USERS:-50}"
close_lead="${CLOSE_LEAD_S:-5}"
for value in "$PRE_S" "$SLOW_S" "$DROP_S" "$PAY_USERS" "$close_lead"; do
  [[ "$value" =~ ^[1-9][0-9]*$ ]] || { echo "시나리오 시간·인원은 양의 정수여야 한다" >&2; exit 2; }
done
(( PRE_S > close_lead )) || { echo "PRE_S는 CLOSE_LEAD_S보다 커야 한다" >&2; exit 2; }

k6_pid=
cleanup() {
  if [[ -n "$k6_pid" ]]; then
    if kill -0 "$k6_pid" 2>/dev/null; then kill "$k6_pid" 2>/dev/null || true; fi
    curl -fsS --max-time 10 -X POST "$PG_URL/pg/admin/faults/reset" >/dev/null || \
      echo "가짜 PG 장애 설정을 자동으로 초기화하지 못했다" >&2
  fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

event_ms() {
  sed -nE "s/.*QA3_EVENT $1 epoch_ms=([0-9]+).*/\1/p" "$log" | tail -n 1
}

await_event() {
  local name="$1" deadline_ms="$2" ms
  while :; do
    ms=$(event_ms "$name")
    if [[ -n "$ms" ]]; then printf '%s\n' "$ms"; return; fi
    if ! kill -0 "$k6_pid" 2>/dev/null || (( $(now_ms) > deadline_ms )); then
      echo "$name 이벤트를 찾지 못했다. 로그: $log" >&2
      return 1
    fi
    sleep 1
  done
}

output=()
if [[ -n "${K6_OUTPUT:-}" ]]; then output=(-o "$K6_OUTPUT"); fi
"${k6_command[@]}" run "${output[@]}" --tag "testid=$testid" --summary-export="$run_dir/k6.json" \
  -e BASE_URL="$BASE_URL" -e PG_URL="${PG_K6_URL:-$PG_URL}" -e PG_SHARED_SECRET="$PG_SHARED_SECRET" \
  -e TOKENS_FILE="${TOKENS_FILE_IN_K6:-$token_file}" -e QA3_BG_GB="$QA3_BG_GB" -e QA3_PAY_GB="$QA3_PAY_GB" \
  "$LT_DIR/k6/qa3.js" > "$log" 2>&1 &
k6_pid=$!

started_ms=$(await_event scenario_start "$(( $(now_ms) + 180000 ))")
close_at_ms=$((started_ms + (PRE_S - close_lead) * 1000))
while (( $(now_ms) < close_at_ms )); do sleep 0.2; done
bash "$LT_DIR/scripts/qa3-start-closing.sh" | tee "$run_dir/closing.log"
recovered_ms=$(await_event recovered "$((started_ms + (PRE_S + SLOW_S + DROP_S + 30) * 1000))")

settle_s=null
deadline_ms=$((recovered_ms + 120000))
while :; do
  counts=$(run_mysql --batch --skip-column-names < "$LT_DIR/sql/qa3-status.sql")
  read -r closing_total captured released pay_total pay_settled <<< "$counts"
  observed_ms=$(now_ms)
  printf '%s\t%s\n' "$((observed_ms - recovered_ms))" "$counts" >> "$run_dir/settlement.tsv"
  if ! [[ "$closing_total" =~ ^[0-9]+$ && "$captured" =~ ^[0-9]+$ && "$released" =~ ^[0-9]+$ \
      && "$pay_total" =~ ^[0-9]+$ && "$pay_settled" =~ ^[0-9]+$ ]]; then
    echo "정리 상태 SQL 결과를 읽지 못했다" >&2
    exit 1
  fi
  if (( observed_ms <= deadline_ms && closing_total == QA3_CLOSING_PARTICIPATIONS &&
        captured + released == closing_total && pay_total == PAY_USERS && pay_settled == pay_total )); then
    settle_s=$(awk -v elapsed="$((observed_ms - recovered_ms))" 'BEGIN {printf "%.3f", elapsed / 1000}')
    break
  fi
  if (( observed_ms >= deadline_ms )); then break; fi
  sleep 1
done

k6_status=0
wait "$k6_pid" || k6_status=$?
k6_pid=
curl -fsS --max-time 10 "$PG_URL/pg/admin/ledger/summary" > "$run_dir/pg.json"
pg_duplicates=$(jq -er '.doubleHoldViolations | numbers' "$run_dir/pg.json")
pg_captured=$(jq -er '.holdsByStatus.CAPTURED | numbers' "$run_dir/pg.json")
pg_released=$(jq -er '.holdsByStatus.RELEASED | numbers' "$run_dir/pg.json")
db_duplicates=$(sql_value "
  SELECT COUNT(*) FROM (
    SELECT j.participation_id FROM payment_job j JOIN participation p ON p.id = j.participation_id
    JOIN group_buy g ON g.id = p.group_buy_id
    WHERE g.name LIKE '[loadtest] qa3%' AND j.job_type = 'HOLD' AND j.status = 'SUCCESS'
    GROUP BY j.participation_id HAVING COUNT(*) > 1
  ) duplicates")
over_capacity=$(sql_value "
  SELECT COUNT(*) FROM (
    SELECT g.id FROM group_buy g LEFT JOIN participation p ON p.group_buy_id = g.id
    WHERE g.name LIKE '[loadtest] qa3%'
    GROUP BY g.id, g.capacity HAVING COUNT(p.id) > g.capacity
  ) exceeded")

jq -n --arg testid "$testid" --argjson recoverySeconds "$settle_s" \
  --argjson closingTotal "$closing_total" --argjson captured "$captured" --argjson released "$released" \
  --argjson payTotal "$pay_total" --argjson paySettled "$pay_settled" \
  --argjson pgDuplicates "$pg_duplicates" --argjson dbDuplicates "$db_duplicates" \
  --argjson pgCaptured "$pg_captured" --argjson pgReleased "$pg_released" \
  --argjson overCapacity "$over_capacity" --argjson k6Exit "$k6_status" \
  '{ $testid, $recoverySeconds, $closingTotal, $captured, $released, $payTotal, $paySettled,
     $pgDuplicates, $dbDuplicates, $pgCaptured, $pgReleased, $overCapacity, $k6Exit }' > "$run_dir/verification.json"
bash "$LT_DIR/scripts/qa3-report.sh" "$run_dir" | tee "$run_dir/report.md"
