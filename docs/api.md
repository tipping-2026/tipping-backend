# 티핑 REST API 계약

기능 명세(U-01~U-15, A-01~A-06, P-01)를 모듈 뷰 컨트롤러 기준으로 정리한 **프론트·백엔드 공통 기준 문서**다.
이 문서와 구현이 다르면 이 문서를 먼저 고친다. 결제대행사와의 약속은 [`pg-contract.md`](pg-contract.md)에 있다.

- 상태 표기: ✅ 구현됨(그대로 씀) / 🔧 구현됨 + 필드·동작 추가 예정(현재 해당 없음) / ⬜ 아직 없음(계약만)
- 필드 이름은 JSON 그대로다. 🔧·⬜의 추가 필드도 **이 이름으로** 만든다. 프론트는 목 데이터를 이 모양으로 만든다.

## 1. 공통 규칙

### 1.1 주소와 연결

| 항목 | 값 |
| --- | --- |
| 기본 경로 | `/api` (같은 출처로 부른다) |
| 개발 | Vite dev proxy: `/api` → `http://localhost:8080`. 서버는 CORS를 열지 않는다 |
| 배포 | nginx(FrontGT)가 정적 파일을 주고 `/api`를 앱 서버로 프록시. SSE는 버퍼링을 끈다(`proxy_buffering off`) |
| 인증 | `Authorization: Bearer <accessToken>` (JWT, Access 토큰만). 로그아웃은 프론트가 토큰을 버리는 것(서버 상태 없음) |
| 문자·시각 | UTF-8. 시각은 `yyyy-MM-dd'T'HH:mm:ss`(KST, 시간대 표기 없음). 금액은 원(정수) |
| 오픈 시각 판단 | 항상 **서버 시각**이 기준이다. 프론트는 응답의 `serverTime`으로 카운트다운한다(각자 PC 시계로 판단 금지) |

### 1.2 응답 모양 (전역 `ApiResponse`)

모든 응답은 성공·실패 모두 이 모양이다(401·403 포함). HTTP 상태 코드도 함께 의미가 있다.

```json
{ "success": true,  "code": "S000", "message": "성공", "data": { } }
{ "success": false, "code": "P001", "message": "모집 중인 공동구매가 아닙니다 (오픈 전 또는 마감)", "data": null }
```

- 프론트는 **`code`로 분기**하고 `message`는 그대로 화면에 보여 줄 수 있다.
- 입력 검증 실패는 `400 C001`(어느 필드인지는 아직 주지 않는다). 필수 쿼리 파라미터 없음·타입 변환 실패·읽을 수 없는 요청 본문도 `400 C001`이다.
- 성공 코드: `S000`(200), `S001`(201 생성).

### 1.3 권한 표기

| 표기 | 뜻 |
| --- | --- |
| 누구나 | 로그인 없이 호출 |
| USER | 로그인한 일반 사용자(관리자도 호출은 되지만 화면은 쓰지 않는다) |
| ADMIN | 관리자만. 일반 사용자는 `403 C003`, 토큰이 없으면 `401 C002` |
| 서버 간 | 브라우저가 부르지 않는다. 서명으로 인증 |

- 내 것이 아닌 참여를 건드리면 존재를 알리지 않으려고 `404 P006`로 답한다.

### 1.4 실시간 갱신 원칙

- **기본은 폴링**이다. 대기 화면(U-07)은 1~2초, 결제 결과(U-11)는 1초마다 조회한다. 새로고침해도 서버 상태로 복원된다.
- SSE(`/api/sse/subscribe`)는 그 위의 **개선**이다. 끊겨도 폴링만으로 화면이 맞아야 한다.

### 1.5 상태 값

| 이름 | 값 |
| --- | --- |
| `GroupBuyStatus` | `SCHEDULED`(모집 예정) → `OPEN`(모집 중) → `CLOSING`(마감 처리 중) → `SUCCEEDED` / `FAILED`(종료: 성사 / 무산) |
| `ParticipationStatus` | `WAITING`(대기, DB 행 없음) → `SEATED`(자리 확보, 결제 10분) → `PAYMENT_PENDING`(결제 보류 성공 = 참여 확정, 마감 전) → `CONFIRMED`(마감 뒤 결제 확정) / `FAILED`(결제 실패·만료·포기) / `CANCELED`(취소·무산 환불로 해제) / `LEFT`(대기 나감) |
| `RiskStatus` | `NORMAL` / `SUSPECT` / `VERIFIED` |
| `PaymentPhase` | `AWAITING_WINDOW`(결제창에서 진행 중) / `CONFIRMING`(결제 확인 중) / `DELAYED`(확인 지연) / `HELD`(보류 성공) / `FAILED` / `EXPIRED` |

- `FAILED`와 `CANCELED`의 구분: 사용자에게 "참여 실패"와 "환불 완료"로 보인다(U-12). 마감 때 목표 미달로 보류가 풀린 참여는 `CANCELED` + `refunded: true`.

## 2. 오류 코드

`code`가 같으면 같은 뜻이다. HTTP 상태와 함께 쓴다.

### 2.1 현재 있는 코드 ✅

| code | HTTP | 이름 | 뜻 |
| --- | --- | --- | --- |
| C001 | 400 | INVALID_INPUT | 입력값이 올바르지 않다 |
| C002 | 401 | UNAUTHORIZED | 로그인이 필요하다(토큰 없음·만료) |
| C003 | 403 | FORBIDDEN | 권한이 없다 |
| C004 | 404 | NOT_FOUND | 없는 경로 |
| C005 | 405 | METHOD_NOT_ALLOWED | 지원하지 않는 요청 방식 |
| C999 | 500 | INTERNAL_ERROR | 서버 오류 |
| A001 | 409 | DUPLICATE_EMAIL | 이미 가입된 이메일 |
| A002 | 401 | INVALID_CREDENTIALS | 이메일 또는 비밀번호가 다르다 |
| G001 | 404 | GROUPBUY_NOT_FOUND | 공구 없음 |
| G002 | 400 | INVALID_PERIOD | 오픈 시각이 마감 시각보다 앞서야 한다 |
| G003 | 400 | TARGET_OVER_CAPACITY | 목표 인원이 정원보다 크다 |
| G004 | 400 | INVALID_PRICE | 가격은 0보다 커야 한다 |
| P001 | 409 | NOT_OPEN_YET | 모집 중인 공구가 아니다(오픈 전 또는 마감) |
| P002 | 409 | ALREADY_JOINED | 이미 자리를 확보한 참여라 대기 나가기 불가 |
| P003 | 403 | CHECK_REQUIRED | 확인 문제를 먼저 풀어야 한다(U-15) |
| P004 | 503 | QUEUE_UNAVAILABLE | 참여 일시 중단(Redis 장애) |
| P005 | 404 | NOT_IN_QUEUE | 이 공구의 대기열에 없다 |
| P006 | 404 | PARTICIPATION_NOT_FOUND | 없는 참여, 또는 내 참여가 아님 |
| Y001 | 503 | PG_UNAVAILABLE | 결제 일시 중단(PG 장애). 10분 제한이 멈춘다 |
| Y002 | 409 | PAYMENT_EXPIRED | 결제 기한(10분)이 지났다 |
| Y003 | 409 | NOT_SEATED | 자리를 확보한 참여가 아니다 |
| Y004 | 409 | ALREADY_PAID | 이미 결제가 보류됐다(이중 결제 방지) |
| Y005 | 409 | NOT_CANCELABLE | 취소할 수 없는 상태(마감 후, 보류 아님) |
| Y006 | 401 | INVALID_SIGNATURE | 콜백 서명 오류 |
| Y007 | 404 | UNKNOWN_ORDER | 알 수 없는 결제 요청(콜백의 키·참여 ID가 맞지 않음) |
| G005 | 409 | OPEN_ALERT_NOT_ALLOWED | 이미 오픈된 공구에는 오픈 알림 신청 불가 |
| N001 | 404 | NOTIFICATION_NOT_FOUND | 내 알림이 아니거나 없음 |
| R001 | 400 | CHALLENGE_FAILED | 확인 문제 오답(오픈 전까지 다시 풀 수 있다) |
| R002 | 409 | CHALLENGE_NOT_OPEN | 확인 문제를 풀 수 없는 상태(정상·이미 푼 계정, 또는 이미 오픈) |

### 2.2 추가 예정 코드

없다. 모두 2.1로 옮겼다(B2~B7 구현 완료).

## 3. 인증 `auth`

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| U-01 | `POST /api/auth/signup` | 누구나 | ✅ |
| U-02 | `POST /api/auth/login` | 누구나 | ✅ |
| U-02 | `GET /api/me` | USER | ✅ |

### POST /api/auth/signup ✅ (U-01)

요청 `{ "email": "newuser@tipping.dev", "password": "password1!", "name": "신입생" }` — 이메일 형식, 비밀번호 8자 이상, 이름 필수.
응답 `201`, `data: null`.
오류: `A001`(중복 이메일), `C001`.

### POST /api/auth/login ✅ (U-02)

요청 `{ "email": "user1@tipping.dev", "password": "password1!" }`

```json
{ "data": { "accessToken": "eyJ...", "role": "USER" } }
```

- `role`이 `ADMIN`이면 프론트는 관리자 페이지로 보낸다. 토큰 유효기간은 서버 설정(`jwt.access-token-validity-seconds`, 기본 1시간). 만료되면 `401 C002`가 오고 프론트는 로그인으로 보낸다.
- 오류: `A002`, `C001`.

### GET /api/me ✅ (U-02, 새로고침 뒤 내 정보)

```json
{ "data": { "id": 2, "email": "user1@tipping.dev", "name": "김재학", "role": "USER" } }
```

## 4. 카탈로그 `itemtype`·`payment` (QA-1: 프론트가 하드코딩하지 않는다)

물품 종류와 결제 수단은 **코드로만 추가**된다. 프론트의 종류 선택·입력 폼·수단 선택은 모두 이 두 API에서 만든다.

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| A-02, U-09 | `GET /api/item-types` | 누구나 | ✅ |
| U-09 | `GET /api/payment-methods` | 누구나 | ✅ |

### GET /api/item-types ✅

```json
{ "data": [
  { "code": "GENERAL", "name": "일반 물품", "inputFields": [] },
  { "code": "EVENT_TICKET", "name": "행사 티켓", "inputFields": [
      { "name": "eventAt", "label": "행사 일시", "inputBy": "ADMIN", "format": "DATETIME", "options": null, "required": true } ] }
] }
```

`InputField` — `name`(키), `label`(물품 종류가 정한 표시 이름), `inputBy`(`ADMIN`: 공구 등록 때 관리자가 / `PARTICIPANT`: 결제 때 참여자가), `format`(`TEXT` | `NUMBER` | `DATETIME` | `SELECT`), `options`(`SELECT`일 때 선택지), `required`.

- 목록의 표시 이름과 입력 라벨은 각 `ItemType` 구현이 제공한다.
- 공구 등록 화면은 종류를 고르면 `inputBy: ADMIN` 항목만 입력란으로 만든다. 결제 화면은 `inputBy: PARTICIPANT` 항목만 만든다.

### GET /api/payment-methods ✅

```json
{ "data": [ { "code": "CARD", "name": "카드" } ] }
```

- 결제 수단 코드는 결제 요청(8절)의 `methodCode`로 쓴다. 수단별 카드 정보 입력은 PG 결제창이 한다(티핑 화면에 없다).

## 5. 공동구매 `groupbuy`

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| A-02 | `POST /api/admin/group-buys` | ADMIN | ✅ |
| U-03 | `GET /api/group-buys?status=` | 누구나 | ✅ |
| U-04 | `GET /api/group-buys/{id}` | 누구나 | ✅ |
| A-03 | (API 없음) | — | 등록 전 확인은 프론트가 입력값으로 미리보기를 만든다. 확인 뒤에 등록 API를 부른다 |

### POST /api/admin/group-buys ✅ (A-02)

```json
{ "name": "학과 맨투맨 공동구매", "description": "…", "price": 29000, "itemTypeCode": "GENERAL",
  "targetCount": 20, "capacity": 40,
  "openAt": "2026-12-05T09:00:00", "closeAt": "2026-12-20T23:59:00",
  "itemValues": { } }
```

- `itemValues`: 종류의 `inputBy: ADMIN` 항목 값(전부 문자열).
- 마감 시각은 **관리자가 입력한 `closeAt`** 그대로다(자정 고정이 아님). 마감 처리는 `closeAt`이 지난 뒤 몇 초 안에 시작된다.
- 응답 `201`, `data`: 새 공구 ID(숫자).
- 오류: `G002`·`G003`·`G004`(값 규칙), `C001`(종류 코드 없음·종류별 필수 항목 빠짐), `C003`.
- 등록 뒤에는 수정·취소가 없다.

### GET /api/group-buys?status= ✅ (U-03)

`status` 생략 시 전부. 값은 `SCHEDULED` | `OPEN` | `CLOSING` | `SUCCEEDED` | `FAILED`. (프론트 탭: 모집 예정 / 모집 중 / 마감 = `CLOSING`+`SUCCEEDED`+`FAILED`)

```json
{ "data": [ {
  "id": 1, "name": "학과 후드티 공동구매", "price": 39000,
  "joinedCount": 2, "targetCount": 30, "capacity": 50,
  "openAt": "2026-12-02T09:00:00", "status": "OPEN",
  "itemTypeCode": "GENERAL", "itemTypeName": "일반 물품", "closeAt": "2026-12-31T23:59:00",
  "serverTime": "2026-12-02T23:20:00"
} ] }
```

- 필드: `id, name, price, joinedCount, targetCount, capacity, openAt, status, itemTypeCode, itemTypeName, closeAt, serverTime`. 각 항목의 `serverTime`은 같은 목록 요청에서 한 번 정한 서버 시각이다.
- `joinedCount` = 자리를 확보한 인원(`capacity − remainingSeats`).

### GET /api/group-buys/{id} ✅ (U-04)

```json
{ "data": {
  "summary": { "id": 1, "name": "…", "price": 39000, "joinedCount": 2, "targetCount": 30, "capacity": 50,
               "openAt": "2026-12-02T09:00:00", "status": "OPEN",
               "itemTypeCode": "GENERAL", "itemTypeName": "일반 물품", "closeAt": "2026-12-31T23:59:00",
               "serverTime": "2026-12-02T23:20:00" },
  "description": "…", "itemValues": { },
  "inputFields": [ ],
  "remainingSeats": 48,
  "serverTime": "2026-12-02T23:20:00"
} }
```

- 필드: `summary, description, itemValues, inputFields, remainingSeats, serverTime`(구현 완료). `serverTime`이 **서버 시각**이다(카운트다운 기준. 별칭 `serverNow`는 쓰지 않는다).
- 버튼 결정(프론트): `status`와 `serverTime`·`openAt`, `remainingSeats`, 내 위험 상태(7절), 내 참여(6절)로 정한다.
  - 오픈 전(`SCHEDULED`): [오픈 알림 받기]. 모집 중(`OPEN`): [참여하기]. 모집 종료(`CLOSING` 이후): "마감". 위험 상태 `SUSPECT`: "확인 필요".
  - `OPEN`이고 `remainingSeats == 0`이면 "정원 마감"을 함께 보여 준다. 그래도 [참여하기]는 눌린다 — 정원 뒤의 참여는 대기 순번을 받고, 취소·포기·만료로 자리가 나면 맨 앞부터 들어간다.
- 오류: `G001`.

## 6. 참여 `participation` (핵심 기능, QA-2)

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| U-06 | `POST /api/group-buys/{groupBuyId}/participations` | USER | ✅ |
| U-07 | `GET /api/group-buys/{groupBuyId}/participations/me` | USER | ✅ |
| U-08 | `DELETE /api/group-buys/{groupBuyId}/participations/me` | USER | ✅ |
| U-12 | `GET /api/me/participations` | USER | ✅ |
| U-12 | `GET /api/participations/{participationId}` | USER | ✅ |
| U-13 | `POST /api/participations/{participationId}/cancel` | USER | ✅ |

### POST /api/group-buys/{groupBuyId}/participations ✅ (U-06 참여하기)

요청 본문 없음. 같은 계정이 여러 번 눌러도 **같은 순번**(멱등).

```json
{ "data": { "queueNo": 1, "status": "SEATED", "estimatedWaitSeconds": 0 } }
```

- 자리가 남았으면 `SEATED`(`estimatedWaitSeconds: 0`), 정원이 찼으면 `WAITING`(`-1` = 아직 모름).
- 오류: `P001`(오픈 전·마감, 서버 시각 기준), `P003`(확인 문제 필요 → 7절), `P004`(참여 일시 중단), `G001`, `C002`.

### GET /api/group-buys/{groupBuyId}/participations/me ✅ (U-07 내 순번, 폴링)

새로고침해도 순번·자리·남은 시간을 복원한다. 1~2초마다 조회한다.

```json
{ "data": {
  "participationId": 17, "queueNo": 37, "aheadCount": 0, "status": "SEATED",
  "estimatedWaitSeconds": 0,
  "payDeadline": "2026-12-04T10:25:00", "payPaused": false,
  "groupBuyStatus": "OPEN", "remainingSeats": 0,
  "serverTime": "2026-12-04T10:16:42"
} }
```

- 필드(구현 완료):
  - `participationId`: `WAITING`이면 `null`(DB 행이 없다). 자리를 확보하면 값이 생기고 결제 API(8절)에 쓴다.
  - `estimatedWaitSeconds`: 대기일 때 예상 초, 아니면 `0`.
  - `payDeadline`: `SEATED`일 때 결제 기한(자리 확보 + 10분. PG 장애로 멈춘 시간은 뒤로 밀린다), 아니면 `null`. `payPaused`: PG 장애로 10분이 멈춘 중이면 `true`.
  - `groupBuyStatus`, `remainingSeats`: 대기 화면에서 "정원 마감"·"모집 종료"를 판단.
  - `serverTime`: 남은 시간 계산 기준.
- 화면 전환: `WAITING` 대기 화면 → `SEATED` 결제 화면 → (8절) → `PAYMENT_PENDING` 결과 화면.
- 대기열에 없는 계정(나갔거나 참여한 적 없음): `404 P005`.
- **구현 메모(B2)**: `aheadCount`는 **자리를 못 받은 대기자 줄에서 내 앞 사람 수**다(자리를 확보한 사람은 세지 않는다). 대기 중이던 사람이 자리를 받으면 입장 워커가 참여 행을 만들 때까지(최대 1초) `status`는 `WAITING`, `aheadCount`는 `0`으로 보일 수 있다. `estimatedWaitSeconds`는 최근 10분 동안 이 공구에서 승격된 속도로 (내 앞 대기자 + 1) / 속도를 계산한다. 승격 기록이 없으면 `-1`(모름)이다(참여하기 응답의 `estimatedWaitSeconds`는 계속 `-1`). 자리를 받으면 알림 `SEATED`가 온다.

### DELETE /api/group-buys/{groupBuyId}/participations/me ✅ (U-08 대기 나가기)

- 대기 중(`WAITING`)일 때만. 순번을 지우고 뒷사람 순번이 앞당겨진다. 응답 `data: null`.
- 오류: `P002`(이미 자리를 확보함 → 결제 포기 U-10을 써야 한다), `P005`.

### GET /api/me/participations ✅ (U-12 내 참여 내역)

```json
{ "data": [ {
  "participationId": 17, "groupBuyId": 1, "groupBuyName": "학과 후드티 공동구매",
  "groupBuyStatus": "OPEN", "closeAt": "2026-12-20T23:59:00", "status": "PAYMENT_PENDING", "refunded": false,
  "queueNo": 37, "confirmedOrder": 37, "capacity": 50,
  "amount": 39000, "methodCode": "CARD", "methodName": "카드",
  "inputValues": { "size": "L" },
  "payDeadline": null, "canCancel": true, "updatedAt": "2026-12-04T10:20:11"
} ] }
```

- `status`가 사용자 표시와 대응: `PAYMENT_PENDING` = 결제 보류 중(참여 확정), `CONFIRMED` = 결제 확정, `CANCELED` + `refunded` = 환불 완료/취소 완료, `FAILED` = 참여 실패. (대기 중인 건은 이 목록에 없다. 대기 화면이 보여 준다.)
- `amount`·`methodCode`는 결제를 시작한 뒤에 값이 생긴다(`SEATED`만이면 `null`).
- `canCancel`: 서버가 판정한 취소 가능 여부(마감 전 + 결제 보류 상태). 프론트가 따로 계산하지 않는다.
- 상태가 바뀌면 SSE(12절)로도 알려 준다. 폴링이면 화면에 있을 때 5초마다.

### GET /api/participations/{participationId} ✅ (U-12 한 건)

위 목록 한 건과 같은 모양을 `data`로 준다. 결제 결과 화면·새로고침 복원에 쓴다. 오류: `P006`.

### POST /api/participations/{participationId}/cancel ✅ (U-13 참여 취소)

- 마감 전, 결제 보류(`PAYMENT_PENDING`)일 때만. 보류를 풀고(ReleaseJob) 자리를 반납한다 — **빈자리는 대기 맨 앞 사람에게 먼저 가고 정원 초과는 0건**이다(R1).
- 응답 `data: null`. 오류: `Y005`, `P006`, `C002`.

## 7. 확인 문제 `risk` (U-15, QA-4)

오픈 1분 전에 계정마다 위험 등급이 매겨진다. 정상 계정에는 이 API가 필요 없다(`status: NORMAL`).

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| U-15 | `POST /api/group-buys/{groupBuyId}/risk/visits` | USER | ✅ |
| U-15 | `GET /api/group-buys/{groupBuyId}/risk/status` | USER | ✅ |
| U-15 | `GET /api/group-buys/{groupBuyId}/risk/challenge` | USER | ✅ |
| U-15 | `POST /api/group-buys/{groupBuyId}/risk/challenge` | USER | ✅ |

- `POST …/risk/visits` — 공구 상세에 들어왔다는 신호. 요청 `{ "deviceId": "브라우저가 만든 임의 UUID(localStorage)" }`, 응답 `data: null`. 상세 화면이 열릴 때 한 번 부른다.
- `GET …/risk/status` — `{ "data": { "status": "NORMAL" } }`. `SUSPECT`면 [참여하기] 대신 "확인 필요"를 보이고 확인 문제를 낸다.
- `GET …/risk/challenge` — `{ "data": { "challengeId": "c-123", "siteKey": "테스트 키" } }`. 확인 문제 위젯(CAPTCHA)에 쓸 값. 오류 `R002`.
- `POST …/risk/challenge` — 요청 `{ "challengeId": "c-123", "answer": "위젯이 준 토큰" }`, 응답 `{ "data": { "status": "VERIFIED" } }`. 틀리면 `400 R001`, 오픈 전까지 다시 풀 수 있다.
- **구현 메모(B7)**: 오픈이 1분 안으로 다가온 공구마다 서버가 한 번 판정해, **의심 계정에만** 등급 행을 만든다(행이 없으면 `NORMAL`). 근거: 같은 기기(`deviceId`)로 접속한 계정 4개 이상(`SHARED_DEVICE`), 같은 분에 가입한 계정 20개 이상(`BURST_SIGNUP`), 이 공구 상세에 한 번도 안 들어온 계정(`NO_VISIT`, API를 바로 부르는 계정). 그래서 **상세 화면이 열릴 때마다 `visits`를 불러야** 정상 계정이 의심받지 않는다. 판정 뒤에 가입한 계정은 정상으로 본다.
- 의심 계정은 **오픈 전에만** 문제를 풀 수 있다(오픈 뒤 `R002`). 못 풀면 오픈 뒤 참여하기가 `P003`으로 거절된다.
- 확인 문제 검증기: 기본(`CAPTCHA_PROVIDER=dev`)은 외부 호출 없이 **답이 `"pass"`면 맞고 그 밖은 오답**(`R001`)이다. `siteKey`는 시험용 공개 키. 배포 때 `CAPTCHA_PROVIDER=turnstile`이면 Cloudflare Turnstile로 검증한다(`CAPTCHA_SITE_KEY`, `CAPTCHA_SECRET` 환경변수; 기본값은 Cloudflare 공개 시험 키라 항상 통과).

## 8. 결제 `payment` (U-09~U-11, P-01 콜백)

자리 확보(`SEATED`) 뒤 10분 안에 결제한다. 흐름은 `pg-contract.md` 1절 그림과 같다.

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| U-09 | `POST /api/participations/{participationId}/payment` | USER | ✅ |
| P-01 | `POST /api/pg/callback` | 서버 간(서명) | ✅ |
| U-10 | `POST /api/participations/{participationId}/give-up` | USER | ✅ |
| U-11 | `GET /api/participations/{participationId}/payment-result` | USER | ✅ |

### POST /api/participations/{participationId}/payment ✅ (U-09 결제하기)

요청 (`methodCode`는 `GET /api/payment-methods`의 코드, `inputValues`는 종류의 `inputBy: PARTICIPANT` 항목 값):

```json
{ "methodCode": "CARD", "inputValues": { "size": "L" } }
```

```json
{ "data": {
  "orderId": "P17-HOLD-1",
  "paymentWindowUrl": "http://localhost:8090/pay?participationId=17&amount=39000&idempotencyKey=P17-HOLD-1&…&sig=…",
  "payDeadline": "2026-12-04T10:25:00"
} }
```

- 프론트는 `paymentWindowUrl`로 **브라우저 전체를 이동**시킨다. 결과는 PG가 티핑 서버로 콜백하고, 브라우저는 `FRONT_RETURN_URL?participationId=17&result=…`로 돌아온다(`result`는 안내용이므로 믿지 않고 `payment-result`를 조회한다).
- `orderId`는 이번 보류의 멱등 키(`idempotencyKey`)와 같은 값이다.
- 서버 검사: 내 참여, `SEATED`, 기한 안, PG 정상, 이미 보류 진행 중 아님, 입력값 검사(종류별 필수·선택지). 이 호출에서 `inputValues`가 참여에 저장된다.
- 오류: `Y001`(PG 장애: 결제 일시 중단, 10분 정지), `Y002`(기한 지남), `Y003`, `Y004`(이미 결제 진행/보류), `C001`(입력 오류), `P006`.

### POST /api/pg/callback ✅ (P-01 결과, 서버 간)

브라우저가 부르지 않는다. 본문·서명·응답·재전송은 `pg-contract.md` 5.1. JWT 없이(`permitAll`) `X-Signature`로만 인증한다. 오류: `Y006`.

### POST /api/participations/{participationId}/give-up ✅ (U-10 결제 포기)

- `SEATED`일 때 바로 자리를 반납한다(대기자 맨 앞에게 자리가 간다). 진행 중인 결제창이 있으면 늦은 성공 콜백은 보류를 풀어 준다.
- 응답 `data: null`. 오류: `Y003`, `P006`.

### GET /api/participations/{participationId}/payment-result ✅ (U-11 결제 결과, 폴링)

결제창에서 돌아온 화면이 1초마다 부른다.

```json
{ "data": {
  "participationId": 17, "status": "PAYMENT_PENDING", "phase": "HELD",
  "confirmedOrder": 37, "capacity": 50,
  "message": "50명 중 37번째로 참여가 확정되었습니다",
  "retryable": false, "serverTime": "2026-12-04T10:21:03"
} }
```

| `phase` | 화면 |
| --- | --- |
| `AWAITING_WINDOW` | (결제창에서 돌아왔으나 아직 아무 결과 없음) "결제 확인 중" |
| `CONFIRMING` | "결제 확인 중". **10초 안에** `HELD`/`FAILED` 또는 `DELAYED`로 바뀐다 |
| `DELAYED` | "확인 지연, 다시 결제하지 마세요". 자리는 복구 때까지 잡혀 있고 복구되면 저절로 정리된다. `retryable: false` |
| `HELD` | 참여 확정(`status: PAYMENT_PENDING`). `confirmedOrder`/`capacity`로 "50명 중 37번째" |
| `FAILED` | 실패 안내(`message`), 자리는 반납됨. `retryable`은 항상 `false`(실패하면 자리를 반납하므로 다시 하려면 새로 참여한다) |
| `EXPIRED` | 10분 초과로 자리 반납 |

- 오류: `P006`.

## 9. 알림함 `auth`(Notification)·`push` (U-14)

알림 종류(`type`): `OPEN_SOON`(오픈 1분 전), `OPEN`(오픈), `SEATED`(대기 끝에 자리 확보), `PARTICIPATION_CONFIRMED`, `PARTICIPATION_FAILED`, `CANCELED`, `GROUPBUY_SUCCEEDED`, `GROUPBUY_FAILED`, `FOLLOW_UP`(물품 종류별 확정 후 안내). 알림은 앱 안 알림함만이다.

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| U-14 | `GET /api/me/notifications?limit=` | USER | ✅ |
| U-14 | `GET /api/me/notifications/unread-count` | USER | ✅ |
| U-14 | `POST /api/me/notifications/{id}/read` | USER | ✅ |
| U-14 | `POST /api/me/notifications/read-all` | USER | ✅ |

- `GET /api/me/notifications` — 최신순. `limit` 기본 30. `{ "data": [ { "id": 41, "type": "PARTICIPATION_CONFIRMED", "message": "…", "read": false, "createdAt": "2026-12-04T10:21:03", "groupBuyId": 1 } ] }`. 연결할 공구가 없는 알림의 `groupBuyId`는 `null`이다.
- `GET …/unread-count` — `{ "data": { "count": 3 } }` (종 아이콘 숫자. 모든 화면에서 30초마다 또는 SSE `notification` 이벤트로 갱신)
- `POST …/{id}/read`, `POST …/read-all` — 응답 `data: null`. 오류 `N001`.

## 10. 오픈 알림 신청 (U-05)

오픈 전 공구에 신청해 두면 오픈 시각에 알림함으로 알림이 온다. (모듈 뷰에 없는 신청 엔티티가 B6에서 추가된다.)

| ID | 메서드·경로 | 권한 | 상태 |
| --- | --- | --- | --- |
| U-05 | `POST /api/group-buys/{groupBuyId}/open-alerts` | USER | ✅ |
| U-05 | `DELETE /api/group-buys/{groupBuyId}/open-alerts` | USER | ✅ |
| U-05 | `GET /api/group-buys/{groupBuyId}/open-alerts/me` | USER | ✅ |

- `POST`: 신청(멱등). 오류 `G005`(이미 오픈), `G001`. `DELETE`: 신청 취소(멱등). `GET …/me`: `{ "data": { "subscribed": true } }`.

## 11. 관리자 `admin`

모두 ADMIN. 일반 사용자 `403 C003`.

| ID | 메서드·경로 | 상태 |
| --- | --- | --- |
| A-01 | `GET /api/admin/group-buys?status=` | ✅ |
| A-04, A-05 | `GET /api/admin/group-buys/{groupBuyId}/status` | ✅ |
| A-04 | `GET /api/admin/group-buys/{groupBuyId}/participants` | ✅ |
| A-06 | `GET /api/admin/payments?keyword=` | ✅ |
| A-02 | `POST /api/admin/group-buys` | ✅ (5절) |

### GET /api/admin/group-buys?status= ✅ (A-01 공구 관리 목록)

5절 목록(`GET /api/group-buys`)과 같은 요소 모양에 `result`를 더한다. `status`는 모든 값을 쓴다(`SCHEDULED`/`OPEN`/`CLOSING`/`SUCCEEDED`/`FAILED`).

```json
{ "data": [ { "id": 4, "name": "졸업앨범 공동구매", "price": 45000, "joinedCount": 25, "targetCount": 20,
              "capacity": 40, "openAt": "…", "closeAt": "…", "status": "SUCCEEDED",
              "itemTypeCode": "GENERAL", "itemTypeName": "일반 물품", "result": "SUCCEEDED" } ] }
```

- `result`: `null`(진행 중) / `SUCCEEDED` / `FAILED`.

### GET /api/admin/group-buys/{groupBuyId}/status ✅ (A-04 모집 중 · A-05 마감 후)

```json
{ "data": {
  "groupBuyId": 1, "groupBuyStatus": "CLOSING", "targetCount": 30, "capacity": 50,
  "joined": 32, "remaining": 18, "waiting": 140,
  "result": null,
  "closingDone": 20, "closingLeft": 12, "closingRetrying": 3,
  "closingUpdatedAt": "2026-12-20T23:59:28",
  "serverTime": "2026-12-20T23:59:30"
} }
```

- `closing*`: 마감 일괄 처리(성사면 확정, 무산이면 해제) 진행 건수 — 완료(SUCCESS·FAIL) / 남음(아직 안 보냄) / 재시도 중(시도했으나 끝나지 않음: 보내는 중·결과 모름·재시도 대기). `closingUpdatedAt`은 이 작업들이 마지막으로 바뀐 시각이다(처리가 끊겼는지 볼 때 쓴다). 마감 판정 전에는 모두 0·null. 처리가 끊겼다 이어지는 것이 여기서 보인다(QA-3 증거). 마감 전에는 모두 `0`. 마감 화면은 3~5초 폴링.

### GET /api/admin/group-buys/{groupBuyId}/participants ✅ (A-04 참여자 명단)

```json
{ "data": [ { "participationId": 17, "name": "김재학", "status": "PAYMENT_PENDING",
              "queueNo": 37, "inputValues": { "size": "L" } } ] }
```

- 자리를 확보한 참여만 나온다(대기자는 `waiting` 숫자로만). 입력 항목별 집계(사이즈별 수량)는 프론트가 `inputValues`로 센다.

### GET /api/admin/payments?keyword= ✅ (A-06 결제 기록 조회)

`keyword`는 이름 또는 이메일의 일부(필수, 2자 이상). 사람 → 시간순.

```json
{ "data": [ {
  "at": "2026-12-04T10:20:01", "participationId": 17, "groupBuyName": "학과 후드티 공동구매",
  "accountName": "김재학", "accountEmail": "user1@tipping.dev",
  "jobType": "HOLD", "methodCode": "CARD", "result": "SUCCESS", "pgMessage": null
} ] }
```

- `jobType`: `HOLD`(보류) / `CAPTURE`(확정) / `RELEASE`(해제). `result`: `PENDING` / `SENT` / `SUCCESS` / `FAIL` / `UNKNOWN`. `pgMessage`: 결제대행사 응답 문구(없으면 `failCode`). 구현에서 더한 필드: `updatedAt`(결과가 마지막으로 바뀐 시각), `attempts`(보낸 횟수), `failCode`. 최대 500건.

## 12. 실시간 알림 SSE `push` (선택 개선)

| 메서드·경로 | 권한 | 상태 |
| --- | --- | --- |
| `GET /api/sse/subscribe?token=<accessToken>` | USER(쿼리 토큰) | ✅ |

- 브라우저 `EventSource`는 헤더를 못 붙여서 **토큰을 쿼리 `token`으로** 받는다(서버는 `/api/sse/` 경로만 쿼리 토큰을 허용한다. 주소가 로그에 남을 수 있으니 짧은 유효기간 토큰을 쓴다). 대안으로 프론트가 `fetch-event-source`로 헤더를 붙여도 된다. 응답 `text/event-stream`(UTF-8). 토큰이 없거나 틀리면 `401`.
- 연결하면 **snapshot**을 먼저 보낸다(재연결 대비). 이벤트 이름과 `data`:

| event | data | 언제 | 프론트 동작 |
| --- | --- | --- | --- |
| `snapshot` | `{ "unreadCount": 3, "participations": [ { "participationId": 17, "groupBuyId": 1, "status": "SEATED" } ] }` (진행 중인 참여만: SEATED·PAYMENT_PENDING) | 연결 직후 | 종 아이콘 숫자·진행 중 참여 반영 |
| `notification` | `StatusEvent`: `{ "type": "notification", "groupBuyId": null, "accountId": 5, "payload": { "id": 41, "type": "SEATED", "message": "…" } }` | 새 알림 | 종 아이콘 숫자 +1 |
| `participation` | `StatusEvent`: `payload: { "participationId": 17, "status": "PAYMENT_PENDING" }` | 내 참여 상태가 바뀜(자리 확보·결제 결과·포기·만료·취소·마감 확정/환불) | U-07·U-11·U-12 화면이 해당 조회 API를 다시 부른다 |
| `groupbuy` | `StatusEvent`: `groupBuyId`, `payload: { "groupBuyId": 1 }` (연결된 모두에게) | 자리가 반납되어 남은 자리가 바뀜 | 상세·목록을 다시 조회 |
| `heartbeat` | `"ping"` | 15초마다 | 무시(연결 유지) |

- `data`는 JSON이다. `participation`·`notification` 이벤트는 해당 계정에게만 가고, 상태를 바꾼 트랜잭션이 **커밋된 뒤에** 나간다.
- 한계: 앱 서버 1대 전제다. 서버가 여러 대면 다른 서버에서 일어난 변화가 오지 않으므로(ChangeDetector 미구현) 폴링이 기본이다. 자리를 받으려고 줄 서는 사람의 순번 변화(앞 사람 수)는 이벤트가 없다 — 1~2초 폴링을 유지한다.
- SSE가 끊기면 프론트는 1.4의 폴링으로 돌아간다. 이벤트는 "다시 조회하라"는 신호이기도 하므로, 받으면 해당 조회 API를 한 번 부르면 된다.

## 13. 한눈에 보는 엔드포인트 표

| ID | 메서드 | 경로 | 권한 | 상태 |
| --- | --- | --- | --- | --- |
| U-01 | POST | `/api/auth/signup` | 누구나 | ✅ |
| U-02 | POST | `/api/auth/login` | 누구나 | ✅ |
| U-02 | GET | `/api/me` | USER | ✅ |
| A-02·U-09 | GET | `/api/item-types` | 누구나 | ✅ |
| U-09 | GET | `/api/payment-methods` | 누구나 | ✅ |
| U-03 | GET | `/api/group-buys` | 누구나 | ✅ |
| U-04 | GET | `/api/group-buys/{id}` | 누구나 | ✅ |
| A-02 | POST | `/api/admin/group-buys` | ADMIN | ✅ |
| U-05 | POST·DELETE | `/api/group-buys/{id}/open-alerts` | USER | ✅ |
| U-05 | GET | `/api/group-buys/{id}/open-alerts/me` | USER | ✅ |
| U-06 | POST | `/api/group-buys/{id}/participations` | USER | ✅ |
| U-07 | GET | `/api/group-buys/{id}/participations/me` | USER | ✅ |
| U-08 | DELETE | `/api/group-buys/{id}/participations/me` | USER | ✅ |
| U-15 | POST | `/api/group-buys/{id}/risk/visits` | USER | ✅ |
| U-15 | GET | `/api/group-buys/{id}/risk/status` | USER | ✅ |
| U-15 | GET·POST | `/api/group-buys/{id}/risk/challenge` | USER | ✅ |
| U-09 | POST | `/api/participations/{pid}/payment` | USER | ✅ |
| P-01 | POST | `/api/pg/callback` | 서버 간 | ✅ |
| U-10 | POST | `/api/participations/{pid}/give-up` | USER | ✅ |
| U-11 | GET | `/api/participations/{pid}/payment-result` | USER | ✅ |
| U-12 | GET | `/api/me/participations` | USER | ✅ |
| U-12 | GET | `/api/participations/{pid}` | USER | ✅ |
| U-13 | POST | `/api/participations/{pid}/cancel` | USER | ✅ |
| U-14 | GET | `/api/me/notifications` | USER | ✅ |
| U-14 | GET | `/api/me/notifications/unread-count` | USER | ✅ |
| U-14 | POST | `/api/me/notifications/{id}/read` | USER | ✅ |
| U-14 | POST | `/api/me/notifications/read-all` | USER | ✅ |
| — | GET | `/api/sse/subscribe?token=` | USER | ✅ |
| A-01 | GET | `/api/admin/group-buys` | ADMIN | ✅ |
| A-04·A-05 | GET | `/api/admin/group-buys/{id}/status` | ADMIN | ✅ |
| A-04 | GET | `/api/admin/group-buys/{id}/participants` | ADMIN | ✅ |
| A-06 | GET | `/api/admin/payments?keyword=` | ADMIN | ✅ |

## 14. 보안 설정 메모 (백엔드)

- `SecurityConfig` permitAll에 추가: `GET /api/item-types`, `GET /api/payment-methods`, `POST /api/pg/callback`(서명 검사), `GET /api/sse/subscribe`는 쿼리 토큰 필터에서 인증.
- `GET /api/group-buys`, `GET /api/group-buys/*`는 이미 permitAll(✅). `/api/admin/**`는 ADMIN.
- 시연 관리자 시드: `admin@tipping.dev`(`data.sql`의 id 1, 이미 있음).

## 변경 이력

| 날짜 | 변경 내용 | 계기 |
| --- | --- | --- |
| 2026-12-02 | 최초 작성: 기능 명세 전체(U-01~U-15, A-01~A-06) + 카탈로그·폴링·SSE·결제 콜백 | 계획 v3.1 B1, 프론트·PG 갈래의 기준 |
