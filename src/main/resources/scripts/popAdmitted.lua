-- WaitingQueueRepository.popAdmitted: 자리를 받은 사람 하나를 꺼낸다. 목록이 비면 공구를 집합에서 뺀다 (한 번에)
-- KEYS[1] = 자리 받은 사람 목록, KEYS[2] = 목록이 있는 공구 집합, ARGV[1] = groupBuyId
local v = redis.call('LPOP', KEYS[1])
if redis.call('LLEN', KEYS[1]) == 0 then
  redis.call('SREM', KEYS[2], ARGV[1])
end
if not v then
  return false
end
return tonumber(v)
