-- 측정 뒤 정확성 확인 (R1). 먼저 SET @gb=<공구 id>; 를 같은 세션에서 한다 (loadtest/scripts/verify.sh GROUP_BUY_ID).
-- over_capacity=0, remaining_ok=1, duplicate_queue_nos=0, duplicate_accounts=0 이어야 통과.
SELECT g.id AS group_buy_id,
       g.capacity,
       g.remaining_seats,
       COUNT(p.id) AS participations,
       GREATEST(COUNT(p.id) - g.capacity, 0) AS over_capacity,
       (g.capacity - g.remaining_seats = COUNT(p.id)) AS remaining_ok,
       COUNT(p.id) - COUNT(DISTINCT p.queue_no) AS duplicate_queue_nos,
       COUNT(p.id) - COUNT(DISTINCT p.account_id) AS duplicate_accounts
FROM group_buy g
LEFT JOIN participation p ON p.group_buy_id = g.id
WHERE g.id = @gb
GROUP BY g.id, g.capacity, g.remaining_seats;

-- DB 대기열(tipping.queue=db)을 쓴 회차만: 줄에 선 수, 상태별 수, 순번(id) 중복
-- (waiting_queue 테이블이 없으면 이 구문은 오류가 난다. Redis 회차는 README의 redis-cli 확인을 쓴다)
SELECT status, COUNT(*) AS n FROM waiting_queue WHERE group_buy_id = @gb GROUP BY status;
SELECT seats AS queue_seat FROM queue_seat WHERE group_buy_id = @gb;
