-- WaitingQueueRepository.admitNext: 반납된 자리를 맨 앞 대기자에게 넘긴다 (카운터를 올리지 않는다 → 새치기 없음)
-- KEYS[1] = 자리를 못 받은 대기자 ZSET, KEYS[2] = 남은 자리, KEYS[3] = 자리 받은 사람 목록(입장 워커가 소비),
-- KEYS[4] = 목록이 있는 공구 집합, ARGV[1] = groupBuyId
-- 반환: 자리를 받은 accountId. 대기자가 없으면 남은 자리를 1 올리고 false(nil)
local popped = redis.call('ZPOPMIN', KEYS[1])
if popped[1] then
  redis.call('RPUSH', KEYS[3], popped[1])
  redis.call('SADD', KEYS[4], ARGV[1])
  return tonumber(popped[1])
end
redis.call('INCR', KEYS[2])
return false
