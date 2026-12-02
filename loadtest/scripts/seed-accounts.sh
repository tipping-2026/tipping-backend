#!/usr/bin/env bash
# 측정용 계정 시드. 사용: DB_HOST=... DB_PORT=... MYSQL_PWD=... loadtest/scripts/seed-accounts.sh [개수=2000] [시작id=1001]
source "$(dirname "$0")/lib.sh"
COUNT="${1:-2000}"
FROM_ID="${2:-1001}"
{ echo "SET @count=$COUNT; SET @from_id=$FROM_ID;"; cat "$(dirname "$0")/../sql/seed-accounts.sql"; } | run_mysql
