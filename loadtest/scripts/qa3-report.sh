#!/usr/bin/env bash
set -euo pipefail
run_dir="${1:?qa3-run.sh가 생성한 회차 결과 폴더를 입력한다}"

cat "$run_dir/verification.json" "$run_dir/k6.json" | jq -sr '
  .[0] as $v | .[1].metrics as $m
  | ($m["bg_req_duration{phase:outage,kind:browse}"]["p(99)"] // "기록 없음") as $browse
  | ($m["bg_req_duration{phase:outage,kind:join}"]["p(99)"] // "기록 없음") as $join
  | def rounded: if type == "number" then (. * 100 | round / 100) else . end;
  ($m.pay_hold_unknown.count // 0) as $unknown
  | ($m.pay_retry_requests.count // 0) as $retried
  | ($m.pay_retry_new_key.count // 0) as $newKeys
  | "| 회차 | 장애 중 조회 p99(ms) | 장애 중 참여 p99(ms) | 정리(초) | 마감 확정·해제 | 결제 확인 | 이중 결제(PG/앱) | 정원 초과 | 판정 |",
    "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |",
    "| \($v.testid) | \($browse | rounded) | \($join | rounded) | \($v.recoverySeconds // "120초 내 미완료") | \($v.captured + $v.released)/\($v.closingTotal) | \($v.paySettled)/\($v.payTotal) | \($v.pgDuplicates)/\($v.dbDuplicates) | \($v.overCapacity) | \(if $v.k6Exit == 0 and $v.recoverySeconds != null and $v.pgCaptured == $v.captured and $v.pgReleased == $v.released and $v.pgDuplicates == 0 and $v.dbDuplicates == 0 and $v.overCapacity == 0 and $unknown > 0 and $retried > 0 and $newKeys == 0 and ($browse|type) == "number" and ($join|type) == "number" then "통과" else "미달 또는 측정 불완전" end) |",
    "",
    "응답 없이 끝난 보류 \($unknown)건, 재시도 \($retried)건, 재시도의 새 키 \($newKeys)건."
'
cat "$run_dir/verification.json" "$run_dir/k6.json" | jq -se '
  .[1].metrics as $m | .[0]
  | .k6Exit == 0 and .recoverySeconds != null and .pgCaptured == .captured and .pgReleased == .released
    and .pgDuplicates == 0 and .dbDuplicates == 0 and .overCapacity == 0
    and ($m.pay_hold_unknown.count // 0) > 0 and ($m.pay_retry_requests.count // 0) > 0
    and ($m.pay_retry_new_key.count // 0) == 0
    and ($m["bg_req_duration{phase:outage,kind:browse}"]["p(99)"] | type) == "number"
    and ($m["bg_req_duration{phase:outage,kind:join}"]["p(99)"] | type) == "number"
' >/dev/null
