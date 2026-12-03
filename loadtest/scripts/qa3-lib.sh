#!/usr/bin/env bash
# QA-3 스크립트 공통. lib.sh(DB 접속 환경변수, 개발 DB 거부)를 먼저 불러온다.
# 환경변수 (스크립트마다 필요한 것만 쓴다):
#   DB_HOST DB_PORT DB_NAME DB_USER MYSQL_PWD   앱 DB (lib.sh)
#   PG_URL                                      가짜 결제대행사 주소 (관리·측정 API, 결제창). 예 http://<PG EC2>:8090
#   PG_SHARED_SECRET                            앱·PG 와 같은 HMAC 비밀값 (qa3-seed-pg.js, qa3.js 가 쓴다)
#   K6_CMD                                      k6 실행 명령 (기본 k6. docker 로 돌리면 그 명령 전체)
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

LT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RESULTS_DIR="$LT_DIR/results"
SEED_ENV="$RESULTS_DIR/qa3-seed.env"
HOLDS_FILE="$RESULTS_DIR/qa3-holds.csv"
K6_CMD="${K6_CMD:-k6}"
mkdir -p "$RESULTS_DIR"

# 이 스크립트들이 건드리는 공구 이름 (loadtest/scripts/reset.sh 의 '[loadtest]%' 에 포함된다)
CLOSING_LIKE='[loadtest] qa3 마감%'
PAY_NAME='[loadtest] qa3 결제'
BG_NAME='[loadtest] qa3 배경'

need_pg() {
  : "${PG_URL:?PG_URL 환경변수가 필요하다 (가짜 결제대행사 주소, 예 http://<PG>:8090)}"
  PG_URL="${PG_URL%/}"
}

need_tool() {
  command -v "$1" >/dev/null 2>&1 || { echo "중단: $1 이(가) 필요하다" >&2; exit 2; }
}

# 한 줄짜리 SQL 결과(값 하나)를 돌려준다
sql_value() {
  run_mysql --batch --skip-column-names -e "$1" | tail -n 1
}

# epoch 밀리초
now_ms() {
  python3 -c 'import time; print(int(time.time()*1000))' 2>/dev/null \
    || python -c 'import time; print(int(time.time()*1000))' 2>/dev/null \
    || echo $(( $(date +%s) * 1000 ))
}
