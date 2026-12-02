-- WaitingQueueRepository.enqueue: 한 번의 원자적 호출로 계정당 1건 + 순번 + 자리 차감
-- KEYS[1] = 대기열 ZSET(줄에 선 모두), KEYS[2] = 순번 카운터, KEYS[3] = 남은 자리, KEYS[4] = 자리를 못 받은 대기자 ZSET
-- ARGV[1] = accountId, ARGV[2] = capacity (자리 키가 없을 때 한 번만 채움)
-- 반환: {순번, 자리 받음(1/0), 이미 줄에 있음(1/0)}
local existing = redis.call('ZSCORE', KEYS[1], ARGV[1])
if existing then
  return {tonumber(existing), 0, 1}
end
redis.call('SETNX', KEYS[3], ARGV[2])
local queueNo = redis.call('INCR', KEYS[2])
redis.call('ZADD', KEYS[1], 'NX', queueNo, ARGV[1])
local seats = tonumber(redis.call('GET', KEYS[3]))
local seated = 0
if seats > 0 then
  redis.call('DECR', KEYS[3])
  seated = 1
else
  redis.call('ZADD', KEYS[4], 'NX', queueNo, ARGV[1])
end
return {queueNo, seated, 0}
