#!/usr/bin/env bash
# 측정용 공구를 새로 만들고 id만 출력한다. 사용: loadtest/scripts/new-group-buy.sh [정원=50] [목표=30] [이름]
source "$(dirname "$0")/lib.sh"
CAPACITY="${1:-50}"
TARGET="${2:-30}"
NAME="${3:-[loadtest] 공구}"
{ echo "SET @capacity=$CAPACITY; SET @target=$TARGET; SET @name='${NAME//\'/}';"; cat "$(dirname "$0")/../sql/new-group-buy.sql"; } \
  | run_mysql --batch --skip-column-names | tail -n 1
