#!/usr/bin/env bash
# 마감 처리를 시작시킨다: QA-3 마감 공구의 closeAt 을 지금으로 당긴다. 앱의 ClosingScheduler(3초 간격)가 곧 집는다.
# qa3-run.sh 가 k6 시작을 보고 자동으로 부른다. 손으로 할 때는 k6 가 뜬 뒤(QA3_EVENT scenario_start) PRE_S - CLOSE_LEAD_S 초 지점에 실행한다.
source "$(dirname "$0")/qa3-lib.sh"
run_mysql -e "UPDATE group_buy SET close_at = NOW() WHERE name LIKE '[loadtest] qa3 마감%' AND closing_result IS NULL"
echo "마감 시작 지시: $(now_ms)"
