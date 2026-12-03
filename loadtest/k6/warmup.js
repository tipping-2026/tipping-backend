// 워밍업: 측정 전에 **다른 공구**로 1회. JIT·연결 풀·Redis 연결을 데운다. 결과는 버린다.
// k6 run -e BASE_URL=... -e GROUP_BUY_ID=<워밍업용 공구 id> -e TOKENS_FILE=... loadtest/k6/warmup.js
import exec from 'k6/execution';
import { join, tokenFor, isFirstPress, summaryTrendStats } from './lib.js';

export const options = {
  scenarios: {
    warmup: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 50),
      timeUnit: '1s',
      duration: __ENV.DURATION || '20s',
      preAllocatedVUs: 50,
      maxVUs: 500,
    },
  },
  summaryTrendStats,
};

export default function () {
  const i = exec.scenario.iterationInTest;
  join(tokenFor(i), {}, isFirstPress(i));
}
