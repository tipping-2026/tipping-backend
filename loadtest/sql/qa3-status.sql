-- QA-3 마감과 결제창에서 시작한 보류의 최종 상태, 사용자 알림을 집계한다.
WITH closing AS (
    SELECT p.id, g.closing_result,
           IF(g.closed_at IS NOT NULL AND (
              (g.closing_result = 'SUCCEEDED' AND p.status = 'CONFIRMED') OR
              (g.closing_result = 'FAILED' AND p.status = 'CANCELED' AND p.refunded)),
              EXISTS (SELECT 1 FROM payment_job j WHERE j.participation_id = p.id AND j.status = 'SUCCESS'
                      AND j.job_type = IF(g.closing_result = 'SUCCEEDED', 'CAPTURE', 'RELEASE'))
              AND EXISTS (SELECT 1 FROM notification n WHERE n.account_id = p.account_id
                          AND n.type = IF(g.closing_result = 'SUCCEEDED', 'GROUPBUY_SUCCEEDED', 'GROUPBUY_FAILED')
                          AND RIGHT(n.message, CHAR_LENGTH(g.name)) = g.name
                          AND n.created_at >= p.created_at), 0) AS settled
    FROM participation p JOIN group_buy g ON g.id = p.group_buy_id
    WHERE g.name LIKE '[loadtest] qa3 마감%'
), payment_window AS (
    SELECT p.id,
           IF(p.status = 'PAYMENT_PENDING' AND
              EXISTS (SELECT 1 FROM payment_job j WHERE j.participation_id = p.id
                      AND j.job_type = 'HOLD' AND j.status = 'SUCCESS')
              AND EXISTS (SELECT 1 FROM notification n WHERE n.account_id = p.account_id
                          AND n.type = 'PARTICIPATION_CONFIRMED' AND n.created_at >= p.created_at), 1, 0) AS settled
    FROM participation p JOIN group_buy g ON g.id = p.group_buy_id
    WHERE g.name = '[loadtest] qa3 결제'
)
SELECT (SELECT COUNT(*) FROM closing),
       (SELECT COUNT(*) FROM closing WHERE settled = 1 AND closing_result = 'SUCCEEDED'),
       (SELECT COUNT(*) FROM closing WHERE settled = 1 AND closing_result = 'FAILED'),
       (SELECT COUNT(*) FROM payment_window),
       (SELECT COUNT(*) FROM payment_window WHERE settled = 1);
