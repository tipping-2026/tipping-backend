#!/usr/bin/env bash
# QA-3 시드: 마감 공구 + 결제 보류 완료 참여(앱 DB) + 같은 보류(가짜 PG 원장). 회차마다 reset 뒤에 한다.
# 사용: PG_URL=... PG_SHARED_SECRET=... loadtest/scripts/qa3-seed.sh
# 규모(기본은 품질 시나리오): QA3_GROUPS=20 QA3_PER_GROUP=50 QA3_FAIL_GROUPS=6 QA3_PRICE=10000
# 계정은 먼저 seed-accounts.sh 3000 1001 로 만들어 둔다(마감 참여는 계정 id 1001부터 쓴다).
source "$(dirname "$0")/qa3-lib.sh"
need_pg

GROUPS_N="${QA3_GROUPS:-20}"
PER_GROUP="${QA3_PER_GROUP:-50}"
FAIL_GROUPS="${QA3_FAIL_GROUPS:-6}"
PRICE="${QA3_PRICE:-10000}"
CLOSING_FROM="${QA3_CLOSING_FROM:-1001}"

existing=$(sql_value "SELECT COUNT(*) FROM group_buy WHERE name LIKE '[loadtest] qa3%'")
if [[ "$existing" != "0" ]]; then
  echo "중단: 이미 QA-3 공구가 $existing 개 있다. 먼저 loadtest/scripts/qa3-reset.sh 를 실행한다." >&2
  exit 2
fi
accounts=$(sql_value "SELECT COUNT(*) FROM account WHERE id BETWEEN $CLOSING_FROM AND $((CLOSING_FROM + GROUPS_N * PER_GROUP - 1))")
if [[ "$accounts" != "$((GROUPS_N * PER_GROUP))" ]]; then
  echo "중단: 마감 참여용 계정이 모자란다 (필요 $((GROUPS_N * PER_GROUP)), 있음 $accounts). seed-accounts.sh 3000 1001 을 먼저 한다." >&2
  exit 2
fi

# 1) 앱 DB
{ echo "SET @groups=$GROUPS_N; SET @per_group=$PER_GROUP; SET @fail_groups=$FAIL_GROUPS; SET @price=$PRICE; SET @closing_from=$CLOSING_FROM;"
  cat "$(dirname "$0")/../sql/qa3-seed.sql"; } \
  | run_mysql --batch --skip-column-names > "$RESULTS_DIR/qa3-seed.tsv"
awk -F'\t' '{ printf "export %s=%s\n", $1, $2 }' "$RESULTS_DIR/qa3-seed.tsv" > "$SEED_ENV"
echo "앱 DB 시드 완료:"; sed 's/^export /  /' "$SEED_ENV"

# 2) 가짜 PG 원장: 참여마다 같은 키·금액으로 보류 (서명한 /pg/holds). 응답이 SUCCESS 인지 검사한다.
run_mysql --batch --skip-column-names -e \
  "SELECT p.id, p.amount FROM participation p JOIN group_buy g ON g.id = p.group_buy_id
   WHERE g.name LIKE '[loadtest] qa3 마감%' ORDER BY p.id" | tr '\t' ',' > "$HOLDS_FILE"
echo "PG 보류 $(wc -l < "$HOLDS_FILE")건을 만든다 ($PG_URL)"
: "${PG_SHARED_SECRET:?PG_SHARED_SECRET 환경변수가 필요하다 (앱·PG 와 같은 값)}"
$K6_CMD run --quiet -e PG_URL="${PG_K6_URL:-$PG_URL}" -e PG_SHARED_SECRET="$PG_SHARED_SECRET" \
  -e HOLDS_FILE="${HOLDS_FILE_IN_K6:-$HOLDS_FILE}" "$LT_DIR/k6/qa3-seed-pg.js"

# 3) 원장 확인
summary=$(curl -fsS "$PG_URL/pg/admin/ledger/summary")
echo "PG 원장: HELD=$(echo "$summary" | jq '.holdsByStatus.HELD') doubleHoldViolations=$(echo "$summary" | jq '.doubleHoldViolations')"
echo "다음: source $SEED_ENV  (k6 qa3.js 가 QA3_BG_GB, QA3_PAY_GB 를 쓴다)"
