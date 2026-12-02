// 공통: 토큰 읽기, 참여하기 요청, 확인(check). 환경변수: BASE_URL, GROUP_BUY_ID, TOKENS_FILE
import http from 'k6/http';
import { check } from 'k6';
import { SharedArray } from 'k6/data';

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
export const GROUP_BUY_ID = __ENV.GROUP_BUY_ID;

if (!GROUP_BUY_ID) {
  throw new Error('GROUP_BUY_ID 환경변수가 필요하다 (-e GROUP_BUY_ID=<공구 id>)');
}

// 한 줄에 토큰 하나. 경로는 k6를 실행하는 곳 기준이거나 절대 경로로 준다.
export const tokens = new SharedArray('tokens', () =>
  open(__ENV.TOKENS_FILE || './tokens.txt').split('\n').map((s) => s.trim()).filter((s) => s.length > 0));

export const summaryTrendStats = ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'];

// i번째 요청: 토큰을 돌려 가며 쓴다. 계정 수보다 요청이 많으면 같은 계정이 다시 누르는 것이다 (멱등 경로).
export function tokenFor(iteration) {
  return tokens[iteration % tokens.length];
}

export function join(token, tags) {
  const res = http.post(`${BASE_URL}/api/group-buys/${GROUP_BUY_ID}/participations`, null, {
    headers: { Authorization: `Bearer ${token}` },
    tags: tags || {},
  });
  check(res, {
    '200 이고 queueNo가 있다': (r) => {
      if (r.status !== 200) {
        return false;
      }
      const queueNo = r.json('data.queueNo');
      return queueNo !== undefined && queueNo !== null;
    },
  });
  return res;
}
