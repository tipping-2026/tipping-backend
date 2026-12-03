// S1a: 초당 200건 × 10초 (열린 모델). 계정 2,000개가 한 번씩 참여한다.
// k6 run -e BASE_URL=... -e GROUP_BUY_ID=... -e TOKENS_FILE=... --summary-export=loadtest/results/s1a-redis.json loadtest/k6/s1a.js
import exec from 'k6/execution';
import { join, tokenFor, isFirstPress, summaryTrendStats } from './lib.js';

export const options = {
  scenarios: {
    s1a: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 200),
      timeUnit: '1s',
      duration: __ENV.DURATION || '10s',
      preAllocatedVUs: 400,
      maxVUs: 3000,
    },
  },
  thresholds: {
    http_req_failed: ['rate==0'],
    checks: ['rate==1'],
  },
  summaryTrendStats,
};

export default function () {
  const i = exec.scenario.iterationInTest;
  join(tokenFor(i), {}, isFirstPress(i));
}
