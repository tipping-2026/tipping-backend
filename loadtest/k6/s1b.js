// S1b: 초당 600건 × 10초 = 6,000건. 계정 2,000개가 평균 3번씩 누른다(다시 누르기 포함, 멱등 경로).
// k6 run -e BASE_URL=... -e GROUP_BUY_ID=... -e TOKENS_FILE=... --summary-export=loadtest/results/s1b-redis.json loadtest/k6/s1b.js
import exec from 'k6/execution';
import { join, tokenFor, isFirstPress, summaryTrendStats } from './lib.js';

export const options = {
  scenarios: {
    s1b: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 600),
      timeUnit: '1s',
      duration: __ENV.DURATION || '10s',
      preAllocatedVUs: 1200,
      maxVUs: 6000,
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
