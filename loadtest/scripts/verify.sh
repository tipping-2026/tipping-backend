#!/usr/bin/env bash
# 측정 뒤 정확성 확인. 사용: loadtest/scripts/verify.sh 공구id
source "$(dirname "$0")/lib.sh"
GB="${1:?공구 id를 준다}"
{ echo "SET @gb=$GB;"; cat "$(dirname "$0")/../sql/verify.sql"; } | run_mysql --table --force 2>&1 | grep -v "doesn't exist" || true
