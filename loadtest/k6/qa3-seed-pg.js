// QA-3 시드(가짜 PG 쪽): 마감 공구 참여마다 같은 키·금액의 보류를 만든다.
// 키는 티핑 규칙 그대로 P{참여id}-HOLD-1 이다 (docs/pg-contract.md 7.1). 서명 = HMAC-SHA256(PG_SHARED_SECRET, 본문 바이트).
// 보통 loadtest/scripts/qa3-seed.sh 가 부른다.
// k6 run -e PG_URL=http://<PG>:8090 -e PG_SHARED_SECRET=... -e HOLDS_FILE=loadtest/results/qa3-holds.csv loadtest/k6/qa3-seed-pg.js
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import crypto from 'k6/crypto';
import { SharedArray } from 'k6/data';

const PG_URL = (__ENV.PG_URL || 'http://localhost:8090').replace(/\/$/, '');
const SECRET = __ENV.PG_SHARED_SECRET;
if (!SECRET) {
  throw new Error('PG_SHARED_SECRET 환경변수가 필요하다');
}

// 한 줄에 "참여id,금액"
const holds = new SharedArray('holds', () =>
  open(__ENV.HOLDS_FILE || './qa3-holds.csv').split('\n').map((s) => s.trim()).filter((s) => s.length > 0)
    .map((s) => s.split(',')));

export const options = {
  scenarios: {
    seed: { executor: 'shared-iterations', vus: 20, iterations: holds.length, maxDuration: '10m' },
  },
  thresholds: { checks: ['rate==1'] },
};

export default function () {
  const [participationId, amount] = holds[exec.scenario.iterationInTest];
  const body = JSON.stringify({
    idempotencyKey: `P${participationId}-HOLD-1`,
    participationId: Number(participationId),
    amount: Number(amount),
    methodCode: 'CARD',
  });
  const res = http.post(`${PG_URL}/pg/holds`, body, {
    headers: { 'Content-Type': 'application/json', 'X-Signature': crypto.hmac('sha256', SECRET, body, 'hex') },
  });
  check(res, {
    'PG 보류 200 SUCCESS': (r) => r.status === 200 && r.json('result') === 'SUCCESS',
  });
}
