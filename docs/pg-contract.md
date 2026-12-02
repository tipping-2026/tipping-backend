# 티핑 ↔ 가짜 결제대행사(PG) 계약

티핑 서버(`tipping`)와 별도 앱 `tipping-fake-pg`가 지키는 약속이다. 두 쪽 모두 이 문서만 보고 구현한다.
이 문서와 코드가 다르면 이 문서를 먼저 고친다(바꾸기 전에 Opus 검토).

- 범위: P-01 결제창, 결제 결과 전달, 보류·확정·해제·조회, P-02 장애 주입이 계약에 미치는 영향
- 금액 단위: 원(정수, `long`). 시각: ISO-8601 `yyyy-MM-dd'T'HH:mm:ss`(KST, 시간대 표기 없음), 만료 시각만 epoch 초
- 인코딩: UTF-8, JSON 본문(`Content-Type: application/json`)

## 1. 한눈에 보기

```
사용자 브라우저
   │ ① 티핑 화면에서 [결제하기]
   ▼
티핑 ──② POST /api/participations/{id}/payment──▶ 응답: paymentWindowUrl (서명 포함)
   │
   │ ③ 브라우저가 paymentWindowUrl로 이동 ──────────────▶ PG 결제창 (P-01)
   │                                                      카드 정보 입력 → PG가 스스로 "보류(hold)" 처리
   │
   │ ④-a 서버 간 콜백: PG ──POST TIPPING_CALLBACK_URL (HMAC 서명)──▶ 티핑   ← 신뢰하는 결과
   │ ④-b 브라우저 이동: PG ──302 returnUrl?result=…──▶ 티핑 화면            ← 안내용 힌트(신뢰 안 함)
   │
   │ ⑤ 콜백이 5초 안에 안 오면 티핑 작업자가 PG에 inquire (같은 idempotencyKey)
   │ ⑥ 마감 때: 티핑 ──POST /pg/captures 또는 /pg/releases──▶ PG
```

- 카드 정보는 PG 화면에서만 입력한다. 티핑 서버는 카드 정보를 받지도 저장하지도 않는다.
- 결제창 결과(콜백)는 **조건부 전이**로 기록한다(티핑 쪽 규칙은 `final-qa123-plan.md` R3). 이미 만료·포기된 참여에 늦게 온 성공 콜백은 티핑이 ReleaseJob을 만들어 보류를 푼다.
- 콜백이 중복되거나 늦게 와도 결과는 하나다(멱등, 5절).

## 2. 환경변수

| 이름 | 읽는 쪽 | 뜻 | 로컬 예시 |
| --- | --- | --- | --- |
| `PG_INTERNAL_URL` | 티핑 | 티핑 서버가 PG를 부르는 주소(서버 간). 결제 보류·확정·해제·조회·헬스 체크 | `http://localhost:8090` (서버 compose: `http://pg:8090`) |
| `PG_PUBLIC_URL` | 티핑 | **브라우저**가 PG 결제창을 여는 주소. `paymentWindowUrl`의 앞부분 | `http://localhost:8090` (배포: PG 서버의 공개 주소) |
| `TIPPING_CALLBACK_URL` | 티핑(창 주소에 넣음), PG(허용 주소 확인용) | PG가 결과를 보내는 티핑의 **서버 간** 주소. PG 서버에서 닿아야 한다 | `http://localhost:8080/api/pg/callback` (배포: 앱 서버 내부 주소) |
| `FRONT_RETURN_URL` | 티핑 | 결제창이 끝난 뒤 브라우저가 돌아갈 프론트 주소(쿼리 앞부분) | `http://localhost:5173/payments/return` |
| `PG_SHARED_SECRET` | 티핑, PG | HMAC-SHA256 공유 비밀값. **저장소에 값을 넣지 않는다**(placeholder만). 개발 기본값은 각 앱 yml의 로컬 전용 문자열 | `local-pg-shared-secret-change-me` |

- 기본값이 있어야 `./gradlew test`가 환경변수 없이 돈다(`application.yml`의 `${PG_INTERNAL_URL:http://localhost:8090}` 형태, 기존 `JWT_SECRET`과 같은 방식).
- PG 앱은 위 중 `TIPPING_CALLBACK_URL`, `PG_SHARED_SECRET`만 읽는다. 나머지 주소는 요청에 실려 온다.

## 3. 서명 (HMAC-SHA256)

공유 비밀값 `PG_SHARED_SECRET`으로 **원본 본문 바이트**에 HMAC-SHA256을 계산해 소문자 16진수 문자열로 보낸다.

- 헤더: `X-Signature: <hex>`
- 대상: 티핑 → PG 요청, PG → 티핑 콜백 **모두** 같은 방식. 본문이 없으면 빈 문자열에 서명한다.
- 검사는 상수 시간 비교(`MessageDigest.isEqual`)로 한다. 다르면 `401`이고 본문은 처리하지 않는다.
- JSON을 다시 직렬화해서 서명하지 않는다. **받은 바이트 그대로** 검사한다.

시험값(양쪽 구현이 같은 값을 내는지 확인):

| 항목 | 값 |
| --- | --- |
| secret | `test-shared-secret` |
| body | `{"idempotencyKey":"P7-HOLD-1","participationId":7,"amount":39000,"result":"SUCCESS"}` |
| X-Signature | `28fe570fa27bd0c0a7087754a98ec1db021a551a7c716b0f1ece3c4a1fcea701` |

## 4. 결제창 (P-01)

### 4.1 창 주소

티핑이 `POST /api/participations/{participationId}/payment` 응답의 `paymentWindowUrl`로 준다. 프론트는 이 주소로 브라우저를 이동시키기만 한다(전체 화면 이동. iframe·팝업 아님).

```
GET {PG_PUBLIC_URL}/pay
    ?participationId=7
    &amount=39000
    &idempotencyKey=P7-HOLD-1
    &methodCode=CARD
    &returnUrl=http%3A%2F%2Flocalhost%3A5173%2Fpayments%2Freturn%3FparticipationId%3D7
    &callbackUrl=http%3A%2F%2Flocalhost%3A8080%2Fapi%2Fpg%2Fcallback
    &expiresAt=1796227200
    &sig=2ee7b34380afe5a19c3811a69ff5620264fcfd9ce939226681b84fe963914715
```

| 파라미터 | 뜻 |
| --- | --- |
| `participationId` | 티핑 참여 ID. PG는 원장에 그대로 기록하고 콜백에 되돌려 준다 |
| `amount` | 보류할 금액(원). 티핑이 정한다. 사용자가 바꿀 수 없다(서명) |
| `idempotencyKey` | 보류 한 건의 멱등 키(5절). 형식 `P{participationId}-HOLD-{attempt}` |
| `methodCode` | 결제 수단 코드(`CARD`…). PG는 수단에 맞는 입력 화면을 낸다. 모르는 코드면 400 안내 화면 |
| `returnUrl` | 창이 끝나면 브라우저가 돌아갈 주소. 티핑이 `FRONT_RETURN_URL` + `?participationId=…`로 만든다 |
| `callbackUrl` | 서버 간 콜백 주소. 티핑이 `TIPPING_CALLBACK_URL`로 채운다 |
| `expiresAt` | 이 창 주소의 만료(epoch 초). 티핑의 결제 기한(`payDeadline`)과 같다 |
| `sig` | 창 주소 서명(아래) |

### 4.2 창 주소 서명

사용자가 주소의 `amount`나 `callbackUrl`을 바꿔 열 수 없게, 티핑이 서명하고 PG가 검사한다.

```
canonical = participationId \n amount \n idempotencyKey \n methodCode \n returnUrl \n callbackUrl \n expiresAt
sig       = hex( HMAC-SHA256(PG_SHARED_SECRET, canonical) )
```

- `\n`은 줄바꿈 한 글자(LF). `returnUrl`·`callbackUrl`은 **URL 인코딩 전의 원래 문자열**로 이어 붙인다.
- 시험값(secret `test-shared-secret`): canonical 값 `7`, `39000`, `P7-HOLD-1`, `CARD`, `http://localhost:5173/payments/return?participationId=7`, `http://localhost:8080/api/pg/callback`, `1796227200` → sig `2ee7b34380afe5a19c3811a69ff5620264fcfd9ce939226681b84fe963914715`
- PG는 `sig`가 틀리거나 `expiresAt`이 지났거나 `callbackUrl`이 자기 설정(`TIPPING_CALLBACK_URL`)과 다르면 **보류를 만들지 않고** 오류 화면을 낸다. 이때 `returnUrl`로 돌려보내지 않는다(서명이 깨진 값은 믿지 않는다).

### 4.3 화면 동작

1. 결제 수단에 맞는 입력 화면(카드: 번호·유효기간·CVC. 가짜라 형식만 본다)을 보여 준다.
2. [결제] → PG가 원장에 보류를 기록한다(P-02 장애 주입이 여기서 적용된다).
3. 결과가 정해지면 **콜백을 먼저 보내고**(4절), 그 뒤 브라우저를 `returnUrl`로 보낸다.
4. 같은 `idempotencyKey`로 창을 다시 열면(새로고침·뒤로 가기) 새 보류를 만들지 않는다. 이미 결과가 있으면 그 결과를 보여 주고 곧바로 `returnUrl`로 보낸다.

## 5. 결과 전달

결과는 두 길로 가고, **믿는 것은 서버 간 콜백 하나뿐이다.**

### 5.1 서버 간 콜백 (신뢰)

```
POST {callbackUrl}            (= TIPPING_CALLBACK_URL)
X-Signature: <hex>
Content-Type: application/json

{
  "idempotencyKey": "P7-HOLD-1",
  "participationId": 7,
  "amount": 39000,
  "methodCode": "CARD",
  "result": "SUCCESS",          // SUCCESS | FAIL
  "pgTxId": "PGTX-000123",      // 보류가 만들어졌을 때만(SUCCESS). FAIL이면 null 가능
  "failCode": null,             // FAIL일 때 이유 코드(7.3 표)
  "message": null,              // 사람이 읽는 설명(선택)
  "occurredAt": "2026-12-04T10:15:30"
}
```

티핑 응답:

| 상황 | 응답 |
| --- | --- |
| 서명 정상, 처리 완료(중복·늦은 콜백 포함) | `200` `{"success":true,"code":"S000",...}` (전역 `ApiResponse`) |
| 서명 틀림 | `401` (본문 처리 안 함) |
| 모르는 `idempotencyKey`/`participationId` | `404` |
| 티핑 일시 오류 | `5xx` → PG가 다시 보낸다 |

- PG 재전송: `200`이 아니거나 3초 안에 응답이 없으면 **1·2·4·8·16초 뒤 최대 5회** 다시 보낸다. 재전송은 같은 본문·같은 서명이다.
- 콜백 전송 실패는 PG의 보류 상태에 영향을 주지 않는다(원장은 이미 확정). 티핑은 콜백이 5초 안에 안 오면 직접 조회한다(6.4).
- 티핑의 처리는 멱등이다: 이미 같은 `idempotencyKey`의 결과를 기록했으면 아무것도 바꾸지 않고 `200`.
- **늦은 콜백(R3)**: 참여가 이미 만료·포기·취소됐는데 `SUCCESS`가 오면 티핑은 상태를 되돌리지 않고 `ReleaseJob`을 만들어 보류를 푼 뒤 `200`을 돌려준다.
- 티핑 보안 설정: 경로 `/api/pg/callback`은 `SecurityConfig`에서 `permitAll`(JWT 없음)이고 **서명 검사가 유일한 인증**이다(B2에서 구현).

### 5.2 브라우저 이동 (안내용, 신뢰 안 함)

```
302 Location: {returnUrl}&result=SUCCESS&idempotencyKey=P7-HOLD-1
```

- `result`: `SUCCESS` | `FAIL` | `PENDING`(PG가 결과를 아직 모름, 사용자가 결과 대기 화면으로 가야 함)
- 프론트는 이 값을 **믿지 않는다.** 화면에 "결과 확인 중"을 띄우고 티핑의 `GET /api/participations/{id}/payment-result`를 폴링해 실제 결과를 본다.
- 콜백이 브라우저 이동보다 늦게 도착해도 폴링이 해결한다(결과가 정해질 때까지 `CONFIRMING`).

## 6. 서버 간 API (티핑 → PG)

기본 주소 `PG_INTERNAL_URL`. 모두 `POST`, JSON, `X-Signature` 필수. 티핑 클라이언트(`PgClient`)의 연결·읽기 제한 시간은 **2초**다.

### 6.1 공통 응답 모양

```json
{
  "result": "SUCCESS",            // SUCCESS | FAIL | UNKNOWN
  "status": "HELD",               // 원장 상태: HELD | CAPTURED | RELEASED | FAILED | PROCESSING | NONE
  "idempotencyKey": "P7-HOLD-1",
  "pgTxId": "PGTX-000123",
  "amount": 39000,
  "failCode": null,
  "message": null,
  "replayed": false               // 같은 키로 다시 온 요청에 저장된 결과를 돌려줬으면 true
}
```

HTTP 상태와 `result`의 관계:

| HTTP | 뜻 | 티핑의 판정 |
| --- | --- | --- |
| `200` + `SUCCESS`/`FAIL` | PG가 **끝까지 처리해 확정한 결과** | 그대로 기록 |
| `200`/`202` + `UNKNOWN` | PG도 아직 모름(처리 중). 아래 6.5 | **결과 모름**(UNKNOWN). 같은 키로 재조회 |
| `400` | 계약 위반(필드 누락·금액 형식) | 코드 버그. 기록 후 알림, 재시도 안 함 |
| `401` | 서명 틀림 | 설정 오류. 재시도 안 함 |
| `409` `IDEMPOTENCY_CONFLICT` | 같은 키로 **다른 내용** 요청 | 코드 버그. 재시도 안 함 |
| `5xx`, 연결 끊김, 2초 초과 | 응답 없음 | **결과 모름**(UNKNOWN). 같은 키로 재조회 |

### 6.2 보류 `POST /pg/holds` (결제창이 내부에서 부르는 API)

```json
{ "idempotencyKey": "P7-HOLD-1", "participationId": 7, "amount": 39000, "methodCode": "CARD" }
```

- **티핑 서버는 이 API를 직접 부르지 않는다.** 카드 정보가 필요해 결제창(4절)이 부른다. PG 앱은 결제창 [결제]와 이 API가 **같은 원장·같은 멱등 규칙**을 쓰게 구현한다(부하·계약 시험에서 직접 부를 수 있다).
- 처리: 새 키면 `HELD`(성공) 또는 `FAILED`(카드 거절 등)를 원장에 기록. 이미 `holdIdempotencyKey`가 해제(`RELEASED`) 표시된 키면 `FAIL` `CANCELLED_BY_RELEASE`(6.4의 "해제 먼저 도착").

### 6.3 확정 `POST /pg/captures`

```json
{ "idempotencyKey": "P7-CAPTURE-1", "holdIdempotencyKey": "P7-HOLD-1", "amount": 39000 }
```

| 대상 상태 | 결과 |
| --- | --- |
| `HELD` | `SUCCESS`, 상태 `CAPTURED` |
| 이미 `CAPTURED`(같은 확정 키) | `SUCCESS`, `replayed: true` (두 번 확정하지 않음) |
| `RELEASED` | `FAIL` `ALREADY_RELEASED` |
| 보류 없음/`FAILED` | `FAIL` `NOT_HELD` |
| 금액 불일치 | `FAIL` `AMOUNT_MISMATCH` |

### 6.4 해제 `POST /pg/releases`

```json
{ "idempotencyKey": "P7-RELEASE-1", "holdIdempotencyKey": "P7-HOLD-1" }
```

| 대상 상태 | 결과 |
| --- | --- |
| `HELD` | `SUCCESS`, 상태 `RELEASED` |
| 이미 `RELEASED` | `SUCCESS`, `replayed: true` |
| 보류 없음 | `SUCCESS`, 상태 `RELEASED` **로 기록**(해제 먼저 도착: 이 키로 나중에 오는 보류는 `CANCELLED_BY_RELEASE`로 거절 — 결과 모름 상태에서 취소해도 돈이 잡히지 않게) |
| `FAILED` | `SUCCESS`(잡힌 돈 없음) |
| `CAPTURED` | `FAIL` `ALREADY_CAPTURED` (이미 확정됨. 환불 기능은 없다) |

- 확정·해제도 `holdIdempotencyKey`로 가리킨다. `pgTxId`를 몰라도(결과 모름 중에도) 해제할 수 있다.

### 6.5 조회 `POST /pg/inquire`

```json
{ "idempotencyKey": "P7-HOLD-1" }
```

- 어떤 작업(보류·확정·해제)의 키든 조회할 수 있다. 응답은 6.1 모양이고 `operation`(`HOLD`|`CAPTURE`|`RELEASE`)이 더 들어간다.
- 키를 처음 보면 `200` `{"result":"UNKNOWN","status":"NONE"}` — "PG가 그런 요청을 받은 적 없다"는 뜻이다. 티핑은 보류 조회에서 `NONE`이면 **돈이 잡히지 않았다**고 보고 실패 처리하되, 늦게 오는 보류에 대비해 ReleaseJob을 만든다.
- 처리 중이면 `202` `{"result":"UNKNOWN","status":"PROCESSING"}`.
- 조회에도 P-02 장애 주입이 적용된다(조회 장애).

### 6.6 헬스 체크 `GET /pg/health`

- 서명 불필요. 정상이면 `200` `{"status":"UP"}`. 티핑 `PgHealthMonitor`가 **10초마다** 부른다.
- 보류(HOLD) 장애 주입(응답 없음, 실패율 100%, 지연 ≥ 2초)이 켜져 있으면 헬스도 실패한다(`503` 또는 무응답). 티핑은 이것으로 [결제하기]를 막고 10분 제한을 멈춘다.

## 7. 멱등 규칙 (R2: 같은 참여에 결제가 두 번 잡히는 일 0건)

### 7.1 키 만들기 (티핑)

| 작업 | 키 | 새 키를 쓰는 때 |
| --- | --- | --- |
| 보류 | `P{participationId}-HOLD-{attempt}` | **PG가 `FAIL`로 확정한 뒤** 사용자가 다시 결제할 때만 `attempt`를 1 올린다 |
| 확정 | `P{participationId}-CAPTURE-1` | 올리지 않는다 |
| 해제 | `P{participationId}-RELEASE-1` | 올리지 않는다 |

- 결과 모름(`UNKNOWN`)이어도 **키를 바꾸지 않는다.** 같은 키로 재조회·재시도한다. 그래서 응답이 끊겨도 보류가 두 번 잡히지 않는다.
- 티핑은 보류가 `HELD`인 참여의 [결제하기]를 막는다(참여 상태 + 작업 행). PG의 멱등은 두 번째 방어선이다.

### 7.2 PG가 지킬 것

- 같은 `idempotencyKey` + 같은 내용 → **같은 결과**를 돌려주고 `replayed: true`. 원장에 새 행·새 `pgTxId`를 만들지 않는다.
- 같은 키 + 다른 내용(금액·참여 ID·수단) → `409 IDEMPOTENCY_CONFLICT`. 상태를 바꾸지 않는다.
- 같은 키 요청이 **동시에** 두 개 오면 한 개만 처리하고 다른 쪽은 처리 중 응답(`202 PROCESSING`)이나 처리 결과를 돌려준다. 보류가 두 개 생기면 계약 위반이다.
- 같은 `participationId`에 서로 다른 키의 보류가 `HELD`로 둘 이상 생기는 것을 막는 것은 **티핑 책임**이다(7.1). PG는 원장에 `participationId`를 기록해 두어 조회·검증에 쓸 수 있게 한다(관리자 A-06 대조용).
- 멱등 결과 저장은 PG 앱 재시작 뒤에도 남는다(파일 DB 또는 H2 파일).

### 7.3 `failCode` 목록

| 코드 | 뜻 | 만들어지는 곳 |
| --- | --- | --- |
| `CARD_DECLINED` | 카드 거절(가짜 입력 규칙: 카드 번호가 `0000`으로 끝남 등, PG 앱이 정함) | 결제창 |
| `INSUFFICIENT_FUNDS` | 한도 초과(시험용: 카드 번호가 `1111`로 끝남) | 결제창 |
| `INVALID_INPUT` | 형식 오류 | 결제창 |
| `INJECTED_FAILURE` | P-02 장애 주입의 "요청 실패" | 모든 요청 |
| `CANCELLED_BY_RELEASE` | 해제가 먼저 도착한 키의 보류 | 보류 |
| `ALREADY_RELEASED` / `ALREADY_CAPTURED` | 상태 충돌 | 확정/해제 |
| `NOT_HELD` | 확정할 보류 없음 | 확정 |
| `AMOUNT_MISMATCH` | 확정 금액이 보류 금액과 다름 | 확정 |
| `EXPIRED_WINDOW` | 결제창 `expiresAt` 지남(보류 만들지 않음) | 결제창 |

## 8. "결과 모름" 코드

티핑 안의 `PaymentResult.UNKNOWN`으로 모은다. 다음 중 하나면 UNKNOWN이다.

1. 2초 안에 응답이 없음(타임아웃), 연결 거부·끊김
2. HTTP `5xx`
3. HTTP `200`/`202`인데 `result: "UNKNOWN"`(PG가 처리 중)
4. 콜백이 5초 안에 오지 않음(보류 한정: 티핑이 직접 `inquire`)

UNKNOWN이면 티핑은 **새 키를 만들지 않고** 같은 키로 `inquire`한다(결과 모름 작업을 먼저, 합계 초당 20건). 사용자에게는 U-11 문구("결제 확인 중", 10초 안에 최종 결과 또는 "확인 지연, 다시 결제하지 마세요")를 보인다. 자리는 복구 때까지 잡아 둔다.

## 9. P-02 장애 주입이 계약에 미치는 영향

PG 앱의 P-02 패널은 요청 종류(`HOLD`, `CAPTURE`, `RELEASE`, `INQUIRE`)마다 따로 켠다.

| 주입 | PG의 동작 |
| --- | --- |
| 응답 지연(초) | 처리는 하고(원장 기록) 응답을 지연 초만큼 늦춘다. 2초보다 길면 티핑은 UNKNOWN을 본다 → 이중 보류 시험의 핵심 |
| 요청 실패(비율) | 해당 비율만큼 처리하지 않고 `200` + `FAIL` + `INJECTED_FAILURE`.<br>**보류(결제창)**: 원장에 `FAILED`를 기록하고 콜백도 같은 결과로 보낸다.<br>**확정·해제**: 아무것도 기록하지 않는다(멱등 결과로 저장하지 않음). 티핑은 이 코드를 **일시 실패**로 보고 같은 키로 백오프 뒤 다시 보낸다 — 다시 보내면 정상 처리된다 |
| 응답 없음(연결 끊김) | **처리는 하고(원장 기록)** 응답 없이 연결을 끊는다. 가장 위험한 경우: 돈은 잡혔는데 티핑은 모른다 → `inquire`로 복구 |

- "응답 없음"에서 처리를 하는 이유: 실제 PG가 처리 뒤 응답만 잃는 상황이 R2·R3 시험의 핵심이기 때문이다. 처리 전에 끊는 경우도 켤 수 있게 옵션 `dropBeforeProcessing`을 둘 수 있다(선택).
- 결제창(P-01)의 보류에는 `HOLD` 주입이 적용된다. 콜백 전송 자체는 주입 대상이 아니다.

## 10. 티핑이 해야 할 것 (구현 순서 B2 참고)

- `PgClient`: `PG_INTERNAL_URL`로 `POST /pg/{captures,releases,inquire}`, `GET /pg/health`. 서명 헤더, 제한 시간 2초. 트랜잭션 **밖에서** 호출한다.
- `PaymentService.requestHold`: 키 생성 → HoldJob 행 → 4.2 서명으로 `paymentWindowUrl` 생성.
- `PaymentController.callback`: 5.1. `permitAll` + 서명 검사 + 조건부 전이 + 늦은 콜백이면 ReleaseJob.
- `PaymentJobWorker`: 확정·해제 실행, 결과 모름 재조회, 콜백이 5초 안에 안 온 HoldJob 재조회.

## 변경 이력

| 날짜 | 변경 내용 | 계기 |
| --- | --- | --- |
| 2026-12-02 | 최초 작성 | 계획 v3.1 critic 2차 지적 1번(PG 계약 문서가 PG 갈래보다 먼저) |
