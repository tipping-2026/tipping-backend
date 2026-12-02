#!/usr/bin/env bash
# 측정용 공구를 새로 만들고 id만 출력한다. 사용: loadtest/scripts/new-group-buy.sh [정원=1000] [목표=500] [이름]
source "$(dirname "$0")/lib.sh"
CAPACITY="${1:-1000}"
TARGET="${2:-500}"
NAME="${3:-[loadtest] 공구}"
{ echo "SET @capacity=$CAPACITY; SET @target=$TARGET; SET @name='${NAME//\'/}';"; cat "$(dirname "$0")/../sql/new-group-buy.sql"; } \
  | run_mysql --batch --skip-column-names | tail -n 1
