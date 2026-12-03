// S3: 한계점 찾기. 초당 요청 수를 계단식으로 올리다가 p99 > 500ms 이거나 실패가 하나라도 나오면 그 계단에서 멈춘다.
// 열린 모델(ramping-arrival-rate): 서버가 느려져도 도착 속도는 그대로다.
// 한계점 = 멈춘 계단의 바로 앞 계단 (결과 JSON의 http_req_duration{step:N}·http_req_failed{step:N} 참고).
// 환경변수: START_RATE(100) STEP_RATE(100) STEPS(30) STEP_SECONDS(10) P99_MS(500)
// k6 run -e BASE_URL=... -e GROUP_BUY_ID=... -e TOKENS_FILE=... --summary-export=loadtest/results/s3-redis.json loadtest/k6/s3.js
// 주의: 계정 수(기본 2,000)보다 요청이 많아지면 같은 계정이 다시 누르게 된다. 처음 참여하는 경로를 계속 재려면
//       계정을 늘려 시드한다(loadtest/scripts/seed-accounts.sh 20000 / generateTokens -Pto=21000).
import exec from 'k6/execution';
import { join, tokenFor, isFirstPress, summaryTrendStats } from './lib.js';

const START_RATE = Number(__ENV.START_RATE || 100);
const STEP_RATE = Number(__ENV.STEP_RATE || 100);
const STEPS = Number(__ENV.STEPS || 30);
const STEP_SECONDS = Number(__ENV.STEP_SECONDS || 10);
const P99_MS = Number(__ENV.P99_MS || 500);

const stages = [];
const thresholds = {};
for (let i = 0; i < STEPS; i++) {
  const rate = START_RATE + STEP_RATE * i;
  stages.push({ target: rate, duration: '1s' });                      // 계단으로 오른다
  stages.push({ target: rate, duration: `${STEP_SECONDS - 1}s` });    // 그 속도를 유지한다
  thresholds[`http_req_duration{step:${i}}`] = [
    { threshold: `p(99)<${P99_MS}`, abortOnFail: true, delayAbortEval: '3s' },
  ];
  thresholds[`http_req_failed{step:${i}}`] = [{ threshold: 'rate==0', abortOnFail: true, delayAbortEval: '3s' }];
}

export const options = {
  scenarios: {
    s3: {
      executor: 'ramping-arrival-rate',
      startRate: START_RATE,
      timeUnit: '1s',
      preAllocatedVUs: 1000,
      maxVUs: 10000,
      stages,
    },
  },
  thresholds,
  summaryTrendStats,
};

export default function () {
  const step = Math.floor(exec.instance.currentTestRunDuration / (STEP_SECONDS * 1000));
  const i = exec.scenario.iterationInTest;
  join(tokenFor(i), { step: String(step) }, isFirstPress(i));
}
