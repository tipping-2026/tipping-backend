-- 측정용 계정 시드. 기본 2,000개(id 1001~3000), 비밀번호는 모두 password1! (data.sql의 BCrypt 해시와 같다).
-- 개수·시작 id를 바꾸려면 같은 세션에서 먼저 SET @count=20000; SET @from_id=1001; 을 한다 (loadtest/scripts/seed-accounts.sh COUNT).
-- 이미 있으면 건너뛴다(INSERT IGNORE). 토큰은 같은 id 범위로 만든다: ./gradlew generateTokens -Pfrom=1001 -Pto=3000
SET SESSION cte_max_recursion_depth = 1000000;
SET @from_id = IFNULL(@from_id, 1001);
SET @count = IFNULL(@count, 2000);

INSERT IGNORE INTO account (id, email, password, name, role, created_at, updated_at)
WITH RECURSIVE n AS (
  SELECT 0 AS i
  UNION ALL
  SELECT i + 1 FROM n WHERE i < @count - 1
)
SELECT @from_id + i,
       CONCAT('load', LPAD(@from_id + i, 6, '0'), '@tipping.dev'),
       '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK',
       CONCAT('부하', @from_id + i),
       'USER', NOW(), NOW()
FROM n;

SELECT COUNT(*) AS loadtest_accounts FROM account WHERE email LIKE 'load%@tipping.dev';
