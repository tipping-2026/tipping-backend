# 측정 준비물 (QA-2 대기열 비교: Redis C안 vs DB A안)

같은 앱을 `TIPPING_QUEUE=redis`(기본)와 `TIPPING_QUEUE=db`로 각각 띄워 같은 시나리오(S1a, S1b, S3)를 재고 비교한다.
측정은 사용자가 정한 클라우드 배치(앱 서버 1대 + MySQL·Redis, k6는 별도 인스턴스, 같은 리전)에서 한다.
이 폴더의 스크립트는 노트북에서 한 번 끝까지 돌려 동작을 확인했다(숫자는 비교용이 아니다).

## 구성

| 경로 | 역할 |
| --- | --- |
| `sql/seed-accounts.sql`, `scripts/seed-accounts.sh` | 계정 시드. 기본 2,000개(id 1001~3000), 비밀번호 `password1!` |
| `sql/new-group-buy.sql`, `scripts/new-group-buy.sh` | 회차마다 **새 공구**를 만들고 id를 출력(키·행이 겹치지 않는다) |
| `scripts/reset.sh` | 이름이 `[loadtest]`로 시작하는 공구와 그 데이터, DB 대기열 고아 행, (선택) Redis 키 삭제 |
| `sql/verify.sql`, `scripts/verify.sh` | 측정 뒤 정확성 확인(정원 초과 0, 순번 중복 0) |
| `k6/warmup.js`, `s1a.js`, `s1b.js`, `s3.js`, `lib.js` | k6 시나리오 |
| `../src/main/java/com/tipping/loadtest/TokenGenerator.java`, Gradle `generateTokens` | 토큰 파일 생성 |
| `../src/main/resources/application-loadtest.yml` | 측정 프로파일(로그 레벨 WARN) |

## 1. 앱 설정 (두 구현 공통 조건)

- Hikari `maximum-pool-size: 20`을 `application.yml`에 명시했다(두 구현 같다).
- 환경변수:

| 환경변수 | 값 | 뜻 |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `loadtest` | 로그를 낮춘다 |
| `TIPPING_QUEUE` | `redis` 또는 `db` | 대기열 구현. 회차마다 하나만 |
| `JWT_SECRET` | 앱과 토큰 생성이 같은 값 | |
| `JWT_ACCESS_TOKEN_SECONDS` | 예 `86400` | 측정 중 토큰이 만료되지 않게 늘린다(기본 3600) |
| `MYSQL_ROOT_PASSWORD`, `SPRING_DATASOURCE_URL`, `SPRING_DATA_REDIS_HOST` | 환경에 맞게 | 접속 정보 |

- Redis는 `appendonly yes`, `appendfsync everysec`(두 구현 모두 켜 둔 채로 비교한다. `deploy/docker-compose.yml`이 그렇게 띄운다).
- DB 대기열(`db`)은 시작할 때 `waiting_queue`, `queue_seat` 테이블을 스스로 만든다.

## 2. 준비 (한 번)

```bash
# 접속 환경변수 (스크립트 공통). 개발 DB(localhost:3307)는 스크립트가 거부한다.
export DB_HOST=<측정 DB 호스트> DB_PORT=3306 DB_NAME=tipping DB_USER=root MYSQL_PWD=<비밀번호>

# 1) 앱을 한 번 띄워 테이블을 만든 뒤 계정 시드
loadtest/scripts/seed-accounts.sh              # 2,000개 (개수·시작 id: seed-accounts.sh 20000 1001)

# 2) 토큰 파일 (앱과 같은 JWT_SECRET, 유효기간)
export JWT_SECRET=<앱과 같은 값> JWT_ACCESS_TOKEN_SECONDS=86400
./gradlew generateTokens -Pfrom=1001 -Pto=3000 -Pout=loadtest/tokens.txt
# 앱 서버에 gradle이 없으면: 이 저장소에서 만들어 k6 인스턴스로 복사한다 (tokens.txt는 .gitignore)
```

## 3. 회차 절차 (구현 × 시나리오마다 반복)

```bash
# 0) 앱을 해당 구현으로 재시작: TIPPING_QUEUE=redis|db, SPRING_PROFILES_ACTIVE=loadtest
# 1) 새 공구 두 개: 워밍업용, 측정용 (기본값은 품질 시나리오 그대로: 정원 50, 목표 30)
WARM=$(loadtest/scripts/new-group-buy.sh 50 30 "[loadtest] warmup")
GB=$(loadtest/scripts/new-group-buy.sh 50 30 "[loadtest] S1a redis")

# 2) 워밍업 1회 (다른 공구). 결과는 버린다
k6 run -e BASE_URL=http://<앱>:8080 -e GROUP_BUY_ID=$WARM -e TOKENS_FILE=loadtest/tokens.txt loadtest/k6/warmup.js

# 3) 측정 (결과 JSON 저장)
k6 run -e BASE_URL=http://<앱>:8080 -e GROUP_BUY_ID=$GB -e TOKENS_FILE=loadtest/tokens.txt \
  --summary-export=loadtest/results/s1a-redis.json loadtest/k6/s1a.js

# 4) 정확성 확인 + 로그/CPU 기록
loadtest/scripts/verify.sh $GB
```

- 시나리오마다 새 공구를 만든다. 같은 공구로 두 번 재면 이미 줄 선 계정이라 첫 참여 경로가 아니다.
- 구현이 바뀌면 앱을 재시작한다(`tipping.queue`는 시작할 때 고른다).
- **통제 항목 기록**: 앱 서버 CPU 사용률(top/vmstat/CloudWatch), MySQL·Redis 설정(AOF `everysec`), Hikari 20, 워밍업 실행 여부, 토큰 유효기간, 커밋 해시(`git rev-parse HEAD`), `http_req_failed` 0 확인.

## 4. 시나리오

모두 **열린 모델**(`constant-arrival-rate`, `ramping-arrival-rate`)이라 서버가 느려져도 도착 속도가 줄지 않는다.
각 요청은 `POST /api/group-buys/{id}/participations`이고 check는 `status == 200`이며 응답 `data.queueNo`가 있어야 통과한다.
`http_req_failed`와 `checks` 임계값이 어기면 k6가 실패로 끝난다.

| 시나리오 | 파일 | 부하 | 의미 |
| --- | --- | --- | --- |
| S1a | `s1a.js` | 초당 200 × 10초 = 2,000건 | 계정 2,000개가 한 번씩 첫 참여 |
| S1b | `s1b.js` | 초당 600 × 10초 = 6,000건 | 같은 계정이 평균 3번씩 누른다(다시 누르기 = 멱등 경로 포함) |
| S3 | `s3.js` | 100/s부터 100씩 10초 간격으로 올림(최대 30계단) | 한계점 찾기 |

- `RATE`, `DURATION`(S1), `START_RATE`, `STEP_RATE`, `STEPS`, `STEP_SECONDS`, `P99_MS`(S3)는 `-e`로 바꿀 수 있다.
- **S3 멈춤 조건**: 계단마다 요청에 `step` 태그를 달고, 계단별 `p(99) < 500ms`와 `http_req_failed rate==0`을 임계값(`abortOnFail`)으로 둔다. 어느 하나가 깨지면 k6가 그 계단에서 중단한다. **한계점 = 중단된 계단의 바로 앞 계단의 초당 요청 수**이다(결과 JSON의 `http_req_duration{step:N}`, `http_req_failed{step:N}`).
- S3는 계정 2,000개를 돌려 쓰므로 누적 요청이 2,000을 넘으면 같은 계정이 다시 누르는 경로가 섞인다. 첫 참여 경로로만 재려면 계정을 늘려 시드한다: `seed-accounts.sh 20000`, `generateTokens -Pto=21000`.
- k6를 Docker로 돌리면: `docker run --rm -v "$PWD/loadtest:/lt" grafana/k6 run -e BASE_URL=... -e GROUP_BUY_ID=... -e TOKENS_FILE=/lt/tokens.txt --summary-export=/lt/results/x.json /lt/k6/s1a.js`

### 결과 읽는 법: 응답 시간을 나눠 본다

k6 요약(`--summary-export`)에는 전체 `http_req_duration`(p99 포함)과 함께 **응답의 `status`와 첫 참여/다시 누름으로 나눈 응답 시간**이 들어 있다.

| 지표 | 뜻 |
| --- | --- |
| `join_first_seated` | 자리를 받은 첫 참여. **DB 참여 확정(직렬 구간)을 지나는 요청은 이것뿐이다** |
| `join_first_waiting` | 자리를 못 받은 첫 참여. 줄 서기(Redis 또는 DB 대기열)와 공구 조회·위험 등급 조회만 한다 |
| `join_repeat_seated`, `join_repeat_waiting` | 같은 계정이 다시 누른 요청(멱등 경로, 읽기) |

- **참여 확정(`group_buy.remaining_seats` 조건부 UPDATE + `participation` INSERT)은 Redis·DB 두 대기열 구현의 공통 비용이다.** 자리를 받은 요청(정원 수, 기본 50건)만 이 구간을 지나고, 나머지(대기·다시 누름)는 지나지 않는다. 그래서 전체 p99는 이 50건의 응답 시간에 영향을 받을 수 있다. 두 구현의 **줄 서기 비용**을 비교하려면 `join_first_waiting`(대기 요청)을, 전체 체감은 전체 p99를 함께 본다.
- 같은 공구의 확정은 `remaining_seats` 한 행의 락 때문에 직렬화되고, 커밋마다 디스크 flush(`innodb_flush_log_at_trx_commit`, `sync_binlog`)가 일어난다. 이 설정은 두 구현에 같은 값으로 두고 기록한다.

### 참여 경로의 DB 쿼리 수 (`JoinQueryCountTest`가 고정한다)

| 경우 | 쿼리 수 | 내용 |
| --- | --- | --- |
| 자리를 못 받음 | 2 | 공구 조회, 위험 등급 조회 (+ 대기열 Lua 1회, DB 대기열이면 INSERT IGNORE·seats 조회 등 4쿼리 안팎) |
| 자리를 받음 | 4 | 공구 조회, 위험 등급 조회, 참여 확정(`decreaseSeat` UPDATE + `participation` INSERT) |
| 다시 누름(이미 참여) | 최대 4 | 공구 조회, 위험 등급 조회, 참여 조회(+ 역방향 OneToOne 후처리 기록 조회 1회) |

위험 등급 조회(`risk_grade` UNIQUE 인덱스 한 번)는 오픈 순간 확인 문제 검사(U-15)의 실제 경로라서 캐시 없이 그대로 둔다. 두 구현이 같다.

## 5. 측정 뒤 정확성 확인 (R1)

```bash
loadtest/scripts/verify.sh $GB
```

| 열 | 통과 |
| --- | --- |
| `over_capacity` | 0 (참여 행이 정원을 넘지 않는다) |
| `remaining_ok` | 1 (`정원 - 남은 자리 == 참여 행 수`) |
| `duplicate_queue_nos`, `duplicate_accounts` | 0 |

- DB 대기열 회차는 `waiting_queue` 상태별 수와 `queue_seat`도 함께 나온다(Redis 회차에서는 해당 표 오류를 숨긴다).
- Redis 회차 확인: `redis-cli ZCARD groupbuy:$GB:queue`(줄에 선 모두), `redis-cli GET groupbuy:$GB:seats`(0이면 자리가 찼다), `redis-cli ZCARD groupbuy:$GB:waiting`(자리를 못 받은 대기자).

## 6. 리셋

```bash
loadtest/scripts/reset.sh                         # DB만
REDIS_HOST=<측정 Redis> loadtest/scripts/reset.sh  # Redis groupbuy:* 키도 지운다 (개발 Redis 6380은 거부)
```

공구를 회차마다 새로 만드므로 반드시 필요하지는 않다. 측정이 끝나 정리할 때 쓴다. 계정 시드는 지우지 않는다.

## 7. 두 구현의 차이 (측정 해석용)

| | Redis(C안) | DB(A안) |
| --- | --- | --- |
| 줄 서기 | Lua 한 번: 순번 INCR + ZADD NX + 자리 DECR (원자) | `INSERT IGNORE`(중복이면 기존 행) → seats를 잠금 없이 읽고 > 0이면 `UPDATE seats = seats - 1 WHERE seats > 0` (문장마다 자동 커밋) |
| 순번 | 공구별 1부터 (INCR) | `waiting_queue.id` (AUTO_INCREMENT, 전역이라 공구별로 1부터가 아니다) |
| 앞 사람 수 | ZSET 순위 O(log N) | `COUNT(*) ... status='WAITING' AND id < 내 id` (인덱스 범위) |
| 반납 승격 | `admitNext.lua` 한 번(원자) | 맨 앞 대기자를 `UPDATE status='ADMITTED' WHERE status='WAITING'`로 집고, 없으면 seats+1 한 뒤 대기자가 생겼는지 다시 본다(원자적이지 않다) |
| 잠금 | 없음(Redis 단일 스레드) | `group_buy` 행 잠금 없음, `queue_seat` 한 행에 UPDATE 경합 (자리가 0이 되면 읽기만 한다) |
| 외부 의존 | Redis | MySQL (FK 없음) |

두 구현 모두 정원 초과 0, 순번 유일, 같은 계정은 한 번만 줄 서기를 지킨다(대기열 계약 테스트 `WaitingQueueContractTest`와 `ParticipationIntegrationTest`를 두 구현에 모두 돌린다).
참여 확정(`group_buy.remaining_seats` 조건부 UPDATE + `participation` INSERT)은 두 구현 모두 같다.

## 8. (선택) 측정 중 Grafana로 보기: k6 지표를 Prometheus로 보내기

k6 요약 파일(`--summary-export`)이 **공식 결과**다. 아래는 측정 중에 응답 시간과 서버 상태를 한 화면(Grafana)에서 보려는 선택 출력이다. 이것을 켜도 기존 실행법과 요약 파일은 그대로다.

Test Node(k6 서버)에서 모니터링 스택(Prometheus 9090, Grafana 3000)을 먼저 띄운다. 띄우는 법은 저장소 `README.md`의 "모니터링" 절을 본다.

```bash
export K6_PROMETHEUS_RW_SERVER_URL=http://localhost:9090/api/v1/write
export K6_PROMETHEUS_RW_TREND_STATS="p(95),p(99),avg,max"     # 대시보드가 p95·p99·avg를 쓴다

k6 run -o experimental-prometheus-rw --tag testid=s1a-redis-1   -e BASE_URL=http://<앱>:8080 -e GROUP_BUY_ID=$GB -e TOKENS_FILE=loadtest/tokens.txt   --summary-export=loadtest/results/s1a-redis.json loadtest/k6/s1a.js
```

- `--tag testid=<회차>`: 회차를 구분하는 이름(예 `s1a-redis-1`). 대시보드 위쪽 "측정 회차" 선택에서 고른다. 회차마다 다르게 붙인다.
- Docker로 돌릴 때: `docker run --rm --network host -e K6_PROMETHEUS_RW_SERVER_URL -e K6_PROMETHEUS_RW_TREND_STATS -v "$PWD/loadtest:/lt" grafana/k6:1.0.0 run -o experimental-prometheus-rw --tag testid=... ... /lt/k6/s1a.js`
- Prometheus가 꺼져 있어도 k6는 요약을 만들지만 remote write 오류 로그가 나온다. 측정 전에 `curl localhost:9090/-/ready`로 확인한다.
- 대시보드의 앱·서버 패널은 k6와 무관하게 Prometheus가 앱 서버(8081, 9100)를 긁어 채운다.

## 9. QA-3 결제대행사 장애 격리

앱 EC2는 앱·MySQL·Redis, PG EC2는 검증용 원장, Test Node는 k6와 모니터링을 실행한다. 아래 명령은 앱 API, 가짜 PG 관리 API, 측정용 MySQL에 접근할 수 있는 Test Node에서 실행한다. 앱 EC2에서 MySQL을 루프백에 바인딩했으면 Test Node의 SSH 포트 포워딩으로 접속한다. DB는 측정용 인스턴스를 사용한다. PG 원장 초기화는 해당 PG의 보류와 원장을 모두 비우므로 QA-3 전용 인스턴스로 실행한다.

### 한 번 준비

MySQL CLI, Bash, curl, jq, k6를 설치하고 측정용 계정 3,000개를 만든다. 앱과 같은 JWT 키로 토큰을 만들고, 결제대행사 서명 키를 환경에서 제공한다. 클라우드 회차는 앱 1대와 별도 PG·Test Node에서 실행하고 동일한 앱 커밋 또는 이미지 태그와 회차별 입력을 기록한다.

```bash
export DB_HOST=127.0.0.1 DB_PORT=3306 DB_NAME=tipping DB_USER=root
export BASE_URL=http://APP_PRIVATE_IP:8080 PG_URL=http://PG_PRIVATE_IP:8090
# MYSQL_PWD, JWT_SECRET, PG_SHARED_SECRET은 배포 환경과 일치시킨다.
bash loadtest/scripts/seed-accounts.sh 3000 1001
./gradlew generateTokens -Pfrom=1001 -Pto=4000 -Pout=loadtest/tokens.txt
```

### 회차 실행

1. 결제 흐름을 시작하기 전 PG가 정상인지 확인한다. 이전 회차가 있으면 전용 PG·DB·Redis에서 §리셋을 실행한다.
2. 시드는 마감 공구 20개, 결제 보류 1,000건을 만든다. 성사 공구 14개와 무산 6개를 섞고 PG에 동일한 보류를 만든다.
3. 자동 실행은 시나리오 시작을 기다렸다가 마감을 시작한다. 평소 조회·참여 트래픽을 유지하면서 PG에 지연, 무응답, 복구를 차례로 적용한다. 50명의 결제 요청과 재시도, 앱의 결과 알림까지 확인한다.

```bash
bash loadtest/scripts/qa3-seed.sh
bash loadtest/scripts/qa3-run.sh qa3-1
# 선택: K6_OUTPUT=experimental-prometheus-rw bash loadtest/scripts/qa3-run.sh qa3-1
```

K6는 지연·무응답 구간의 조회와 참여 p99를 분리한다. PG 복구 로그의 시각부터 120초 동안 1초 간격으로 DB를 읽는다. 마감 확정·해제와 보류 확인이 완료됐고 각 참여의 알림이 생성된 첫 시점을 기록한다. PG 원장과 티핑 DB에서 이중 보류, 정원 초과, PG와 DB의 확정·해제 건수를 대조한다.

`results/qa3-1/`에 k6 요약, 이벤트 로그, 정리 시계열, 검증 JSON, 발표에 붙일 표(`report.md`)가 생긴다. 시험 실패와 목표 미달은 종료 코드에 반영된다. 같은 커밋·구성으로 `qa3-2`, `qa3-3`까지 반복한다. 축소판은 환경변수 `QA3_GROUPS`, `QA3_PER_GROUP`, `QA3_FAIL_GROUPS`, `PAY_USERS`, `PRE_S`, `SLOW_S`, `DROP_S`, `POST_S`를 조정한다.

### 리셋

```bash
REDIS_HOST=127.0.0.1 REDIS_PORT=6379 bash loadtest/scripts/qa3-reset.sh
```

위 명령은 앱 EC2의 측정 DB·Redis와 전용 가짜 PG를 대상으로 실행한다. DB에 QA-3 계정 시드는 남겨 두고, 대기열 키는 해당 회차의 공구 ID만 삭제한다. 앱의 PG 헬스 체크가 정상으로 돌아온 뒤 다음 회차를 시드한다.
