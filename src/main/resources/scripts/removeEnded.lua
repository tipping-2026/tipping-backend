-- WaitingQueueRepository.removeEnded: 끝난 참여가 남긴 줄 항목만 지운다
-- KEYS[1] = 대기열 ZSET(줄에 선 모두), KEYS[2] = 자리를 못 받은 대기자 ZSET
-- ARGV[1] = accountId, ARGV[2] = 지울 순번. 계정의 현재 순번이 ARGV[2]일 때만 지운다(그 사이 다시 섰으면 건드리지 않는다)
-- 반환: 지웠으면 1, 아니면 0
local score = redis.call('ZSCORE', KEYS[1], ARGV[1])
if score and tonumber(score) == tonumber(ARGV[2]) then
  redis.call('ZREM', KEYS[1], ARGV[1])
  redis.call('ZREM', KEYS[2], ARGV[1])
  return 1
end
return 0
