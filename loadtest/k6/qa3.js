// QA-3 (결제대행사 장애 격리) 측정 시나리오. 열린 모델.
//
// 시나리오 문장: 자정, 모집이 끝난 공구 20건의 결제 확정·환불 1,000건이 결제대행사(PG)로 나가는 중에 PG 응답이 느려지더니 끊긴다.
// 같은 시각 다른 공구에서는 자리 잡은 재학생들이 결제를 진행하고(결과를 몰라 다시 결제를 시도), 다른 재학생들은 공구를 둘러본다.
//
// 이 스크립트가 하는 일 (시간은 setup 이 끝난 순간 0초):
//   chaos   PRE_S 초에 PG 를 "느려짐"(요청 종류마다 응답 지연 SLOW_DELAY_S 초) → SLOW_S 초 뒤 "끊김"(응답 없음) → DROP_S 초 뒤 복구.
//           PG 관리 API(PUT /pg/admin/faults/{종류}, POST /pg/admin/faults/reset)를 부른다. 각 시점을 QA3_EVENT 로 남긴다.
//   browse  배경: 다른 공구 목록·상세 조회 (kind=browse)
//   join    배경: 다른 공구 참여 신청, 계정마다 처음 한 번 (kind=join). 계정이 모자라면 같은 계정이 다시 누른다(멱등)
//   pay     자리 잡은 재학생 PAY_USERS 명이 결제 → 결과를 모름 → 같은 참여로 다시 결제를 시도 (멱등 키 재사용 경로 포함)
// 마감 처리(확정·환불 1,000건)는 앱 DB 의 closeAt 으로 시작한다: qa3-run.sh 가 QA3_EVENT scenario_start 를 보고
// PRE_S - CLOSE_LEAD_S 초 뒤에 loadtest/scripts/qa3-start-closing.sh 를 부른다.
//
// 조건 1(장애 동안 조회·참여 신청 p99 < 1초)은 bg_req_duration{phase:outage} 로 잰다. phase = pre | outage | post,
// stage = pre | slow | drop | post. 조건 2(복구 뒤 정리 시간)는 qa3-run.sh, 조건 3(이중 결제 0)도 qa3-run.sh 가 잰다.
//
// 실행: loadtest/scripts/qa3-run.sh 가 이 스크립트와 정리 시간 측정·검증을 한 번에 돌린다. 직접 돌릴 때:
//   k6 run -e BASE_URL=http://<앱>:8080 -e PG_URL=http://<PG>:8090 -e PG_SHARED_SECRET=... \
//     -e QA3_BG_GB=<배경 공구 id> -e QA3_PAY_GB=<결제 공구 id> -e TOKENS_FILE=loadtest/tokens.txt \
//     --tag testid=qa3-1 --summary-export=loadtest/results/qa3-1.json loadtest/k6/qa3.js
// 환경변수(기본): PRE_S=30 SLOW_S=60 DROP_S=120 POST_S=60 SLOW_DELAY_S=3 BROWSE_RATE=50 JOIN_RATE=10
//   PAY_USERS=50 PAY_FROM=2001 BG_FROM=2201 BG_USERS=1800 TOKENS_BASE_ID=1001 PAY_CALLBACK_LOST_PCT=100
//   FAULT_TYPES=HOLD,CAPTURE,RELEASE,INQUIRE
import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import crypto from 'k6/crypto';
import { SharedArray } from 'k6/data';
import { Counter, Rate, Trend } from 'k6/metrics';

const num = (name, fallback) => (__ENV[name] !== undefined && __ENV[name] !== '' ? Number(__ENV[name]) : fallback);

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const PG_URL = (__ENV.PG_URL || 'http://localhost:8090').replace(/\/$/, '');
const SECRET = __ENV.PG_SHARED_SECRET;
const BG_GB = __ENV.QA3_BG_GB;
const PAY_GB = __ENV.QA3_PAY_GB;
if (!BG_GB || !PAY_GB) {
  throw new Error('QA3_BG_GB, QA3_PAY_GB 환경변수가 필요하다 (loadtest/scripts/qa3-seed.sh 가 만든 results/qa3-seed.env 를 source 한다)');
}
if (!SECRET) {
  throw new Error('PG_SHARED_SECRET 환경변수가 필요하다 (앱·PG 와 같은 값)');
}

const PRE_S = num('PRE_S', 30);
const SLOW_S = num('SLOW_S', 60);
const DROP_S = num('DROP_S', 120);
const POST_S = num('POST_S', 60);
const SLOW_DELAY_S = num('SLOW_DELAY_S', 3);
const TOTAL_S = PRE_S + SLOW_S + DROP_S + POST_S;
const BROWSE_RATE = num('BROWSE_RATE', 50);
const JOIN_RATE = num('JOIN_RATE', 10);
const PAY_USERS = num('PAY_USERS', 50);
const PAY_FROM = num('PAY_FROM', 2001);
const BG_FROM = num('BG_FROM', 2201);
const BG_USERS = num('BG_USERS', 1800);
const TOKENS_BASE_ID = num('TOKENS_BASE_ID', 1001);
const CALLBACK_LOST_PCT = num('PAY_CALLBACK_LOST_PCT', 100);
const FAULT_TYPES = (__ENV.FAULT_TYPES || 'HOLD,CAPTURE,RELEASE,INQUIRE').split(',').map((s) => s.trim()).filter((s) => s);
const PG_TIMEOUT = __ENV.PG_TIMEOUT || '2s'; // 사용자가 PG 응답을 기다리는 시간. 넘기면 "결과를 모른다"

const tokens = new SharedArray('tokens', () =>
  open(__ENV.TOKENS_FILE || './tokens.txt').split('\n').map((s) => s.trim()).filter((s) => s.length > 0));

function tokenOf(accountId) {
  const t = tokens[accountId - TOKENS_BASE_ID];
  if (!t) {
    throw new Error(`계정 ${accountId} 의 토큰이 없다 (TOKENS_FILE, TOKENS_BASE_ID 확인)`);
  }
  return t;
}

// ---------------------------------------------------------------- 지표
// 배경 요청(조회·참여 신청)의 응답 시간과 실패. 태그: kind, phase, stage
const bgDuration = new Trend('bg_req_duration', true);
const bgFailed = new Rate('bg_req_failed');
// 결제 사용자 흐름 (이중 결제 0 은 PG 원장과 DB 로 qa3-run.sh 가 센다. 여기는 흐름이 실제로 일어났는지 센다)
const payHoldSubmitted = new Counter('pay_hold_submitted');     // 결제대행사에 보류를 보낸 수(처음)
const payHoldUnknown = new Counter('pay_hold_unknown');         // 제한 시간 안에 응답이 없었다 = 결과를 모른다
const payHoldAnswered = new Counter('pay_hold_answered');       // 응답을 받았다(장애 전에 끝난 경우)
const payRetry = new Counter('pay_retry_requests');             // 다시 결제하기 요청 수(티핑)
const payRetrySameKey = new Counter('pay_retry_same_key');      // 200: 같은 멱등 키(orderId)로 돌아옴 (정상)
const payRetryNewKey = new Counter('pay_retry_new_key');        // 200 인데 키가 달라졌다 (이중 결제 위험, 0이어야 한다)
const payRetryBlocked503 = new Counter('pay_retry_pg_unavailable'); // 503 Y001: 장애라 결제 진입을 막음
const payRetryAlreadyPaid = new Counter('pay_retry_already_paid');  // 409 Y004: 이미 보류됨(이중 결제 방지)
const payRetryOther = new Counter('pay_retry_other');
const payWindowReplayed = new Counter('pay_window_replayed');  // 같은 키로 결제창을 다시 열자 PG가 새 보류 없이 결과로 돌려보냄(302)
const payWindowForm = new Counter('pay_window_form_again');    // 창이 다시 입력 화면을 보여 줌(PG에 이 키의 결과가 아직 없음)
const payFinalHeld = new Counter('pay_final_held');            // 마지막 확인에서 결제 보류 성공(HELD)
const payFinalNotHeld = new Counter('pay_final_not_held');     // 마지막 확인에서 아직 HELD 아님(복구 뒤 정리를 기다리는 중)
const payWindowDuration = new Trend('pay_window_duration', true);

export const options = {
  scenarios: {
    browse: {
      executor: 'constant-arrival-rate', exec: 'browse', rate: BROWSE_RATE, timeUnit: '1s', duration: `${TOTAL_S}s`,
      preAllocatedVUs: 50, maxVUs: 1000,
    },
    join: {
      executor: 'constant-arrival-rate', exec: 'join', rate: JOIN_RATE, timeUnit: '1s', duration: `${TOTAL_S}s`,
      preAllocatedVUs: 20, maxVUs: 1000,
    },
    pay: {
      executor: 'per-vu-iterations', exec: 'pay', vus: PAY_USERS, iterations: 1, maxDuration: `${TOTAL_S + 120}s`,
    },
    chaos: {
      executor: 'shared-iterations', exec: 'chaos', vus: 1, iterations: 1, maxDuration: `${TOTAL_S + 60}s`,
    },
  },
  thresholds: {
    // 조건 1: 장애 동안 조회·참여 신청의 99% 가 1초 안
    'bg_req_duration{phase:outage}': ['p(99)<1000'],
    'bg_req_duration{phase:outage,kind:browse}': ['p(99)<1000'],
    'bg_req_duration{phase:outage,kind:join}': ['p(99)<1000'],
    'bg_req_duration{stage:slow}': ['p(99)<1000'],
    'bg_req_duration{stage:drop}': ['p(99)<1000'],
    // 비교용(기준선과 복구 뒤): 통과 여부가 아니라 요약에 값이 나오게 하려는 것이다
    'bg_req_duration{phase:pre}': ['p(99)<1000'],
    'bg_req_duration{phase:post}': ['p(99)<1000'],
    'bg_req_failed{phase:outage}': ['rate<0.01'],
    'bg_req_failed{phase:pre}': ['rate<0.01'],
    'bg_req_failed{phase:post}': ['rate<0.01'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// ---------------------------------------------------------------- 시간
function elapsedS(data) {
  return (Date.now() - data.t0) / 1000;
}

function stageAt(e) {
  if (e < PRE_S) {
    return { phase: 'pre', stage: 'pre' };
  }
  if (e < PRE_S + SLOW_S) {
    return { phase: 'outage', stage: 'slow' };
  }
  if (e < PRE_S + SLOW_S + DROP_S) {
    return { phase: 'outage', stage: 'drop' };
  }
  return { phase: 'post', stage: 'post' };
}

function sleepUntil(data, offsetS) {
  const wait = (data.t0 + offsetS * 1000 - Date.now()) / 1000;
  if (wait > 0) {
    sleep(wait);
  }
}

function event(data, name) {
  // qa3-run.sh 가 로그에서 이 줄을 찾는다
  console.log(`QA3_EVENT ${name} epoch_ms=${Date.now()} elapsed_s=${elapsedS(data).toFixed(2)}`);
}

// ---------------------------------------------------------------- setup
export function setup() {
  // 결제 사용자가 결제용 공구에 참여해 자리를 잡아 둔다 (SEATED). 결제는 장애 직전에 시작한다.
  const pay = [];
  for (let u = 0; u < PAY_USERS; u++) {
    const token = tokenOf(PAY_FROM + u);
    const headers = { Authorization: `Bearer ${token}` };
    const joined = http.post(`${BASE_URL}/api/group-buys/${PAY_GB}/participations`, null, { headers, tags: { name: 'setup-join' } });
    if (joined.status !== 200 || joined.json('data.status') !== 'SEATED') {
      throw new Error(`결제 사용자 ${PAY_FROM + u} 가 자리를 못 잡았다: ${joined.status} ${joined.body}`);
    }
    const me = http.get(`${BASE_URL}/api/group-buys/${PAY_GB}/participations/me`, { headers, tags: { name: 'setup-me' } });
    const pid = me.json('data.participationId');
    if (!pid) {
      throw new Error(`결제 사용자 ${PAY_FROM + u} 의 참여 id 를 못 읽었다: ${me.status} ${me.body}`);
    }
    pay.push({ account: PAY_FROM + u, pid });
  }
  const data = { t0: Date.now(), pay };
  event(data, 'scenario_start');
  return data;
}

// ---------------------------------------------------------------- 배경 트래픽
function recordBg(res, kind, t) {
  const tags = { kind, phase: t.phase, stage: t.stage };
  bgDuration.add(res.timings.duration, tags);
  bgFailed.add(res.status !== 200, tags);
}

export function browse(data) {
  const t = stageAt(elapsedS(data));
  const i = exec.scenario.iterationInTest;
  const list = i % 2 === 0;
  const res = http.get(list ? `${BASE_URL}/api/group-buys?status=OPEN` : `${BASE_URL}/api/group-buys/${BG_GB}`, {
    tags: { kind: 'browse', phase: t.phase, stage: t.stage, name: list ? 'GET /api/group-buys' : 'GET /api/group-buys/{id}' },
  });
  check(res, { '조회 200': (r) => r.status === 200 });
  recordBg(res, 'browse', t);
}

export function join(data) {
  const t = stageAt(elapsedS(data));
  const i = exec.scenario.iterationInTest;
  const token = tokenOf(BG_FROM + (i % BG_USERS));
  const res = http.post(`${BASE_URL}/api/group-buys/${BG_GB}/participations`, null, {
    headers: { Authorization: `Bearer ${token}` },
    tags: { kind: 'join', phase: t.phase, stage: t.stage, name: 'POST /api/group-buys/{id}/participations' },
  });
  check(res, {
    '참여 신청 200 이고 queueNo 가 있다': (r) => r.status === 200 && r.json('data.queueNo') !== undefined,
  });
  recordBg(res, 'join', t);
}

// ---------------------------------------------------------------- 결제 사용자
function authHeaders(token) {
  return { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };
}

function queryOf(url) {
  const out = {};
  const q = url.indexOf('?') >= 0 ? url.substring(url.indexOf('?') + 1) : '';
  q.split('&').forEach((kv) => {
    const eq = kv.indexOf('=');
    if (eq > 0) {
      out[kv.substring(0, eq)] = decodeURIComponent(kv.substring(eq + 1).replace(/\+/g, ' '));
    }
  });
  return out;
}

// 티핑에 결제하기 (U-09). 결제창 주소의 PG 주소는 우리가 닿는 PG_URL 로 바꾼다(배포의 공개 주소와 달라도 되게).
function requestPayment(token, participationId, t, name) {
  const res = http.post(`${BASE_URL}/api/participations/${participationId}/payment`,
    JSON.stringify({ methodCode: 'CARD', inputValues: {} }),
    { headers: authHeaders(token), tags: { kind: 'pay', phase: t.phase, stage: t.stage, name } });
  if (res.status === 200) {
    const windowUrl = res.json('data.paymentWindowUrl');
    return { status: 200, orderId: res.json('data.orderId'), windowUrl, params: queryOf(windowUrl) };
  }
  let code = null;
  try {
    code = res.json('code');
  } catch (e) {
    code = null;
  }
  return { status: res.status, code };
}

// PG 로 보류를 직접 보낸다 (서버 간 /pg/holds, 서명). 콜백이 가지 않으므로 티핑은 이 결과를 모른다 = 결과를 모르는 결제.
function holdDirect(params, t) {
  const body = JSON.stringify({
    idempotencyKey: params.idempotencyKey,
    participationId: Number(params.participationId),
    amount: Number(params.amount),
    methodCode: params.methodCode,
  });
  return http.post(`${PG_URL}/pg/holds`, body, {
    headers: { 'Content-Type': 'application/json', 'X-Signature': crypto.hmac('sha256', SECRET, body, 'hex') },
    timeout: PG_TIMEOUT,
    tags: { kind: 'pg', phase: t.phase, stage: t.stage, name: 'PG /pg/holds' },
  });
}

// 브라우저로 결제창에 카드 정보를 입력해 결제한다 (P-01). PG 가 콜백을 먼저 보내므로 티핑은 결과를 안다. 응답이 늦어 사용자가 모른다.
function holdWindow(params, t) {
  const form = Object.assign({}, params, { cardNumber: '4242424242424242', cardExpiry: '12/30', cardCvc: '123' });
  return http.post(`${PG_URL}/pay`, form, {
    redirects: 0, timeout: PG_TIMEOUT, tags: { kind: 'pg', phase: t.phase, stage: t.stage, name: 'PG POST /pay' },
  });
}

// 같은 결제창 주소를 다시 연다(새로고침·뒤로 가기, 계약 4.3-4). 키의 결과가 이미 있으면 PG 는 새 보류 없이 302 로 돌려보낸다.
function reopenWindow(params, t) {
  const qs = Object.keys(params).map((k) => `${k}=${encodeURIComponent(params[k])}`).join('&');
  const res = http.get(`${PG_URL}/pay?${qs}`, {
    redirects: 0, timeout: PG_TIMEOUT, tags: { kind: 'pg', phase: t.phase, stage: t.stage, name: 'PG GET /pay' },
  });
  payWindowDuration.add(res.timings.duration);
  if (res.status === 302) {
    payWindowReplayed.add(1);
  } else if (res.status === 200) {
    payWindowForm.add(1);
  }
  return res;
}

// 다시 결제하기: 티핑에 다시 요청 → 같은 키면 결제창을 다시 연다. 새 키가 오면 이중 결제 위험이다.
function retryPayment(data, token, me, firstKey) {
  const t = stageAt(elapsedS(data));
  payRetry.add(1);
  const r = requestPayment(token, me.pid, t, 'POST /api/participations/{id}/payment (다시)');
  if (r.status === 200) {
    if (r.orderId === firstKey) {
      payRetrySameKey.add(1);
    } else {
      payRetryNewKey.add(1);
    }
    reopenWindow(r.params, t);
  } else if (r.status === 503) {
    payRetryBlocked503.add(1);
  } else if (r.status === 409) {
    payRetryAlreadyPaid.add(1);
  } else {
    payRetryOther.add(1);
  }
}

export function pay(data) {
  const u = exec.scenario.iterationInTest;
  const me = data.pay[u];
  const token = tokenOf(me.account);
  const direct = u < Math.round((PAY_USERS * CALLBACK_LOST_PCT) / 100);
  const end = PRE_S + SLOW_S + DROP_S;

  // 1) 장애 직전: 결제하기 (정상 구간, PG 정상이라 결제창 주소가 온다)
  sleepUntil(data, Math.max(0, PRE_S - 2) + Math.random() * 2);
  const first = requestPayment(token, me.pid, stageAt(elapsedS(data)), 'POST /api/participations/{id}/payment');
  check(first, { '처음 결제하기 200': (r) => r.status === 200 });
  if (first.status !== 200) {
    return;
  }

  // 2) 카드 정보를 입력하는 사이 장애가 시작된다. PG 에 보류를 보낸다: 보류는 만들어지지만 응답이 늦거나 오지 않는다.
  sleepUntil(data, PRE_S + 1 + Math.random() * 3);
  const t = stageAt(elapsedS(data));
  payHoldSubmitted.add(1);
  const held = direct ? holdDirect(first.params, t) : holdWindow(first.params, t);
  if (held.status === 0) {
    payHoldUnknown.add(1);
  } else {
    payHoldAnswered.add(1);
  }

  // 3) 결과를 모르니 다시 결제를 시도한다: 장애 시작 직후, 장애 한가운데, 복구 직후
  sleepUntil(data, PRE_S + 5 + Math.random() * 3);
  retryPayment(data, token, me, first.orderId);
  sleepUntil(data, PRE_S + SLOW_S + DROP_S * 0.5 + Math.random() * 3);
  retryPayment(data, token, me, first.orderId);
  sleepUntil(data, end + 3 + Math.random() * 3);
  retryPayment(data, token, me, first.orderId);

  // 4) 결제 결과 화면(폴링)이 HELD 가 될 때까지 잠깐 본다. 복구 뒤 정리가 느리면 HELD 가 아닐 수 있다(그 시간은 qa3-run.sh 가 잰다).
  let phase = null;
  for (let i = 0; i < 10; i++) {
    const res = http.get(`${BASE_URL}/api/participations/${me.pid}/payment-result`, {
      headers: authHeaders(token), tags: { kind: 'pay', name: 'GET /api/participations/{id}/payment-result' },
    });
    phase = res.status === 200 ? res.json('data.phase') : null;
    if (phase === 'HELD') {
      break;
    }
    sleep(3);
  }
  if (phase === 'HELD') {
    payFinalHeld.add(1);
  } else {
    payFinalNotHeld.add(1);
  }
}

// ---------------------------------------------------------------- 장애 주입
function setFaults(data, config) {
  FAULT_TYPES.forEach((type) => {
    const res = http.put(`${PG_URL}/pg/admin/faults/${type}`, JSON.stringify(config), {
      headers: { 'Content-Type': 'application/json' }, tags: { kind: 'chaos', name: 'PUT /pg/admin/faults/{type}' },
    });
    if (res.status !== 200) {
      throw new Error(`장애 주입 실패 ${type}: ${res.status} ${res.body}`);
    }
  });
}

export function chaos(data) {
  sleepUntil(data, PRE_S);
  setFaults(data, { delaySeconds: SLOW_DELAY_S, failureRatePercent: 0, noResponse: false, dropBeforeProcessing: false });
  event(data, 'slow_start');
  sleepUntil(data, PRE_S + SLOW_S);
  setFaults(data, { delaySeconds: 0, failureRatePercent: 0, noResponse: true, dropBeforeProcessing: false });
  event(data, 'drop_start');
  sleepUntil(data, PRE_S + SLOW_S + DROP_S);
  const res = http.post(`${PG_URL}/pg/admin/faults/reset`, null, { tags: { kind: 'chaos', name: 'POST /pg/admin/faults/reset' } });
  if (res.status !== 200) {
    throw new Error(`장애 복구 실패: ${res.status} ${res.body}`);
  }
  event(data, 'recovered');
}

export function teardown(data) {
  event(data, 'scenario_end');
}
