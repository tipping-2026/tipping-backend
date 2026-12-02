-- 측정용 공구 하나를 새로 만든다. 회차마다 새 id를 쓰므로 Redis 키·DB 대기열 행이 서로 겹치지 않는다.
-- 먼저 SET @capacity=1000; SET @target=500; SET @name='[loadtest] S1a redis'; 를 같은 세션에서 한다 (loadtest/scripts/new-group-buy.sh).
SET @capacity = IFNULL(@capacity, 1000);
SET @target = IFNULL(@target, 500);
SET @name = IFNULL(@name, '[loadtest] 공구');

INSERT INTO group_buy (name, description, price, item_type_code, item_values, target_count, capacity, remaining_seats,
                       open_at, close_at, created_at, updated_at)
VALUES (@name, '측정용 공구', 10000, 'GENERAL', '{}', @target, @capacity, @capacity,
        NOW() - INTERVAL 1 MINUTE, NOW() + INTERVAL 7 DAY, NOW(), NOW());

SELECT LAST_INSERT_ID() AS group_buy_id;
