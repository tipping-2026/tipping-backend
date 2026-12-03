-- QA-3 측정 시드: 마감 공구 N개 + 그 참여(결제 보류 완료) + 배경용 공구 + 결제용 공구.
-- 먼저 같은 세션에서 SET 한다 (loadtest/scripts/qa3-seed.sh가 한다). 값이 없으면 기본(품질 시나리오 그대로):
--   @groups=20 (마감 공구 수)  @per_group=50 (공구마다 결제 보류 완료 참여, 20 × 50 = 1,000건)
--   @fail_groups=6 (그중 목표 미달 = 무산 → Release 로 나가는 공구 수)  @price=10000  @closing_from=1001 (참여 계정 시작 id)
--   @bg_capacity=5000 (배경 참여용 공구 정원)  @pay_capacity=200 (결제용 공구 정원)
-- 만드는 것:
--   1) "[loadtest] qa3 마감 NN" 공구: close_at 은 아직 먼 미래(+7일). 측정 시작 직후 qa3-start-closing.sh 가 지금으로 당긴다.
--      성사 공구는 목표 < 참여 수(→ Capture), 무산 공구는 목표 > 참여 수(→ Release).
--   2) 공구마다 참여 @per_group 건: 상태 PAYMENT_PENDING(결제 보류 성공) + 보류 키 P{id}-HOLD-1 + 성공한 HoldJob 행.
--      가짜 PG 원장의 보류는 qa3-seed.sh 가 이어서 만든다(같은 키·금액으로 /pg/holds). 그래야 확정·해제가 실제로 PG 에 나간다.
--   3) "[loadtest] qa3 배경"(배경 트래픽의 조회·참여 신청 대상), "[loadtest] qa3 결제"(자리 잡은 재학생이 결제하는 공구).
-- 계정 배치(accounts 시드는 1001~4000 3,000개): 1001~2000 마감 참여 / 2001~2200 결제 사용자 / 2201~4000 배경 참여 사용자.
SET SESSION cte_max_recursion_depth = 1000000;
SET @groups = IFNULL(@groups, 20);
SET @per_group = IFNULL(@per_group, 50);
SET @fail_groups = LEAST(IFNULL(@fail_groups, 6), @groups);
SET @price = IFNULL(@price, 10000);
SET @closing_from = IFNULL(@closing_from, 1001);
SET @bg_capacity = IFNULL(@bg_capacity, 5000);
SET @pay_capacity = IFNULL(@pay_capacity, 200);

-- 1) 마감 공구. i < @fail_groups 는 무산(목표 = 참여 수 + 5), 나머지는 성사(목표 = 참여 수의 60%).
--    정원은 참여 수 + 10 (목표 ≤ 정원 규칙을 지킨다). remaining_seats = 정원 - 참여 수.
INSERT INTO group_buy (name, description, price, item_type_code, item_values, target_count, capacity, remaining_seats,
                       open_at, close_at, created_at, updated_at)
WITH RECURSIVE n AS (
  SELECT 0 AS i
  UNION ALL
  SELECT i + 1 FROM n WHERE i < @groups - 1
)
SELECT CONCAT('[loadtest] qa3 마감 ', LPAD(i + 1, 2, '0')),
       'QA-3 측정용: 결제 보류 완료 참여가 마감 처리를 기다린다',
       @price, 'GENERAL', '{}',
       IF(i < @fail_groups, @per_group + 5, GREATEST(1, (@per_group * 6) DIV 10)),
       @per_group + 10, 10,
       NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 7 DAY, NOW(), NOW()
FROM n;

-- 2) 참여: 공구 순서(id)대로 계정 id 를 이어 붙인다. 결제 보류 성공 상태(확정 전), 보류 키는 아래에서 id 로 채운다.
INSERT INTO participation (group_buy_id, account_id, queue_no, status, seated_at, pay_deadline, method_code, input_values,
                           amount, hold_key, pg_tx_id, confirmed_at, refunded, created_at, updated_at)
WITH RECURSIVE k AS (
  SELECT 0 AS j
  UNION ALL
  SELECT j + 1 FROM k WHERE j < @per_group - 1
)
SELECT g.id, @closing_from + (g.rn - 1) * @per_group + k.j, k.j + 1, 'PAYMENT_PENDING',
       NOW() - INTERVAL 5 MINUTE, NOW() + INTERVAL 1 DAY, 'CARD', '{}',
       @price, NULL, 'SEED', NOW() - INTERVAL 4 MINUTE, 0, NOW(), NOW()
FROM (SELECT id, ROW_NUMBER() OVER (ORDER BY id) AS rn
      FROM group_buy WHERE name LIKE '[loadtest] qa3 마감%') g
CROSS JOIN k;

UPDATE participation SET hold_key = CONCAT('P', id, '-HOLD-1')
WHERE hold_key IS NULL AND group_buy_id IN (SELECT id FROM group_buy WHERE name LIKE '[loadtest] qa3 마감%');

INSERT INTO payment_job (job_type, participation_id, method_code, idempotency_key, hold_key, amount, status, attempts,
                         next_run_at, pg_tx_id, created_at, updated_at)
SELECT 'HOLD', p.id, 'CARD', p.hold_key, NULL, @price, 'SUCCESS', 1, NOW(), 'SEED', NOW(), NOW()
FROM participation p
WHERE p.group_buy_id IN (SELECT id FROM group_buy WHERE name LIKE '[loadtest] qa3 마감%');

-- 3) 배경용·결제용 공구 (오픈 1분 전 위험 판정에 걸리지 않게 open_at 은 과거)
INSERT INTO group_buy (name, description, price, item_type_code, item_values, target_count, capacity, remaining_seats,
                       open_at, close_at, created_at, updated_at)
VALUES ('[loadtest] qa3 배경', 'QA-3 측정용: 장애와 무관한 다른 공구(조회·참여 신청)', @price, 'GENERAL', '{}',
        100, @bg_capacity, @bg_capacity, NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 7 DAY, NOW(), NOW()),
       ('[loadtest] qa3 결제', 'QA-3 측정용: 자리 잡은 재학생이 결제하는 공구', @price, 'GENERAL', '{}',
        30, @pay_capacity, @pay_capacity, NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 7 DAY, NOW(), NOW());

-- 결과 (key<TAB>value). qa3-seed.sh 가 환경 파일로 바꾼다.
SELECT 'QA3_BG_GB' AS k, id AS v FROM group_buy WHERE name = '[loadtest] qa3 배경'
UNION ALL SELECT 'QA3_PAY_GB', id FROM group_buy WHERE name = '[loadtest] qa3 결제'
UNION ALL SELECT 'QA3_CLOSING_GROUPS', COUNT(*) FROM group_buy WHERE name LIKE '[loadtest] qa3 마감%'
UNION ALL SELECT 'QA3_CLOSING_PARTICIPATIONS', COUNT(*) FROM participation
  WHERE group_buy_id IN (SELECT id FROM group_buy WHERE name LIKE '[loadtest] qa3 마감%')
UNION ALL SELECT 'QA3_SUCCEED_GROUPS', COUNT(*) FROM group_buy
  WHERE name LIKE '[loadtest] qa3 마감%' AND target_count <= capacity - remaining_seats
UNION ALL SELECT 'QA3_FAIL_GROUPS', COUNT(*) FROM group_buy
  WHERE name LIKE '[loadtest] qa3 마감%' AND target_count > capacity - remaining_seats;
