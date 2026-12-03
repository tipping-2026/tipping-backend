# 티핑 (Tipping) — 조건부 공동구매 서버

분산시스템아키텍처특론 과제. 핵심 기능 **참여하기 + 순번 (QA-2, Redis 대기열 + DB 자리)** 을 구현했다.
설계는 모듈 뷰·클래스 다이어그램(`60221317_정우주_티핑-모듈뷰.eapx`)을 그대로 따른다.

## 실행

준비: Docker Desktop, Java 25

```bash
docker compose up -d          # MySQL(3307) + Redis(6380). 이 PC의 Memurai가 6379를 쓰므로 6380을 쓴다
./gradlew bootRun             # 서버 8080, 시작할 때 시연 데이터(data.sql)를 넣는다
```

- Swagger: http://localhost:8080/swagger-ui.html
- 테스트: `./gradlew test` (docker compose가 떠 있어야 한다)

## 시연 계정 (로컬 전용)

| 이메일 | 역할 | 비밀번호 |
| --- | --- | --- |
| admin@tipping.dev | ADMIN | `password1!` |
| user1 ~ user5@tipping.dev | USER | `password1!` |

비밀값(DB 비밀번호, JWT 키)은 로컬 기본값이며 `MYSQL_ROOT_PASSWORD`, `JWT_SECRET` 환경변수로 바꾼다.

## 시연 공구

| id | 이름 | 상태 | 쓰임 |
| --- | --- | --- | --- |
| 1 | 학과 후드티 공동구매 (정원 50) | 모집 중 | 참여 → SEATED |
| 2 | 한정판 학교 텀블러 (정원 3) | 모집 중 | 넷째부터 WAITING |
| 3 | 학생회 굿즈 키링 | 오픈 예정 | 참여 → NOT_OPEN_YET |
| 4 | 졸업앨범 공동구매 | 마감 | 참여 → NOT_OPEN_YET |

## 시연 상태 되돌리기

```bash
docker exec tipping-mysql mysql -uroot -plocal-root-pw tipping -e "DELETE FROM payment_job; DELETE FROM follow_up_record; DELETE FROM participation; DELETE FROM notification; DELETE FROM group_buy WHERE id > 4; DELETE FROM account WHERE id > 6; UPDATE group_buy SET remaining_seats = capacity, closing_result = NULL, closed_at = NULL;"
docker exec tipping-redis redis-cli FLUSHDB
```

## 구조

`com.tipping.{global, auth, groupbuy, itemtype, participation, risk}` 아래 `controller → dto → service → repository → entity`.
참여하기: `JoinPolicy.check` → Redis Lua 한 번(`scripts/enqueue.lua`: 계정당 1건·순번·자리 차감) → 자리를 받았으면 DB 조건부 UPDATE + 참여 저장(한 트랜잭션) → 실패하면 Redis 자리를 되돌림(R1).

## 결제대행사(PG) 연결과 환경변수

결제는 별도 앱(`tipping-fake-pg`)과 `docs/pg-contract.md`의 약속으로 주고받는다. API 목록은 `docs/api.md`.

| 환경변수 | 기본값(로컬) | 뜻 |
| --- | --- | --- |
| `PG_INTERNAL_URL` | `http://localhost:8090` | 서버 → PG (보류 조회·확정·해제·헬스 체크) |
| `PG_PUBLIC_URL` | `http://localhost:8090` | 브라우저 → PG 결제창 |
| `TIPPING_CALLBACK_URL` | `http://localhost:8080/api/pg/callback` | PG → 티핑 콜백 주소 |
| `FRONT_RETURN_URL` | `http://localhost:5173/payments/return` | 결제창이 끝난 뒤 브라우저가 돌아갈 주소 |
| `PG_SHARED_SECRET` | 로컬 전용 placeholder | HMAC-SHA256 공유 비밀값 (배포 때 반드시 바꾼다) |

- PG 앱이 꺼져 있으면 10초 안에 "결제 일시 중단"으로 판정되어 결제하기가 막힌다(`PgHealthMonitor`). 켜지면 저절로 풀리고 멈춘 시간만큼 결제 기한이 밀린다.
- 예약 작업(결제 작업자·결제 만료·마감·입장 워커·헬스 체크)은 `tipping.scheduling.enabled=false`로 끌 수 있다(테스트가 그렇게 한다).

## 알려진 비용 (QA-2 측정 때 볼 것)

- `Participation.followUpRecord`는 역방향 `@OneToOne`이라 Hibernate가 즉시 로딩한다. **순번 조회(`getMyPosition`)처럼 `Participation`을 읽을 때마다 `follow_up_record` 조회가 쿼리 1회 더 나간다.** 참여하기(쓰기) 경로는 참여를 읽지 않아 영향이 없다.
- 순번 조회의 `aheadCount`는 "자리를 못 받은 대기자 줄에서 내 앞 사람 수"다(Redis `waiting` ZSET 순위).

## 배포 (클라우드 측정 배치)

배치: **앱 서버 EC2 1대**(앱 + MySQL + Redis, 아래 compose) / **가짜 PG는 별도 EC2**(`tipping-fake-pg`) / **k6는 별도 인스턴스**. 모두 같은 리전·같은 VPC. 인스턴스 종류·크기는 배치 뷰에서 정한다.

```bash
# 앱 서버 (Docker, docker compose 필요)
git clone <저장소> && cd tipping
cp deploy/.env.example deploy/.env      # 모든 CHANGE_ME·주소 자리표시자를 채운다. deploy/.env는 올리지 않는다
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
curl localhost:8080/api/item-types      # 확인
```

- **GHCR 이미지로 띄우기(서버 권장)**: CI가 `main`에서 올린 `ghcr.io/tipping-2026/tipping-backend:<APP_TAG>`를 받는다. 소스를 서버에 빌드하지 않는다. `.env`의 `APP_TAG`는 `latest` 또는 `sha-<짧은 커밋 해시>`(고정하려면 후자).
  ```bash
  docker compose -f deploy/docker-compose.yml --env-file deploy/.env pull app
  docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d
  ```
  패키지가 비공개면 먼저 `docker login ghcr.io`. 로컬에서 소스로 직접 빌드할 때만 `up -d --build`를 쓴다.
- 앱 컨테이너는 `TZ=Asia/Seoul`로 뜬다(MySQL과 같은 시계). UTC 호스트에서 JVM 시계가 달라 시간 판단이 어긋나는 것을 막는다.
- `deploy/docker-compose.yml`: `app`(Dockerfile 멀티스테이지, temurin 25), `mysql:8.4`, `redis:7.4`(`appendonly yes`, `appendfsync everysec`, 볼륨). MySQL·Redis는 서버 안(127.0.0.1)에만 열어 측정 스크립트가 쓴다. 외부에는 앱 8080만 연다.
- 비밀값(`MYSQL_ROOT_PASSWORD`, `JWT_SECRET`, `TICKET_SECRET`, `PG_SHARED_SECRET`)과 PG·프론트 주소는 `deploy/.env`에만 둔다. 비어 있으면 compose가 멈춘다. `PG_SHARED_SECRET`은 가짜 PG 서버와 **같은 값**이어야 한다.
- 주소 4개(`docs/pg-contract.md` 2절): `PG_INTERNAL_URL`(앱→PG, 사설 IP), `PG_PUBLIC_URL`(브라우저→PG 결제창), `TIPPING_CALLBACK_URL`(PG→앱, PG 서버에서 닿는 앱 주소), `FRONT_RETURN_URL`(결제 뒤 돌아갈 프론트).
- 보안 그룹: 앱 8080은 프론트(nginx)·k6·PG 서버에서만, PG 8090은 앱·브라우저(결제창)·k6에서만, MySQL·Redis는 열지 않는다.
- QA-2 측정 때 구현을 바꾸려면 `.env`의 `TIPPING_QUEUE`(`redis`/`db`)를 고치고 `docker compose ... up -d app`으로 앱만 다시 띄운다. 측정 절차는 `loadtest/README.md`.
- 이미지 확인: Dockerfile을 빌드해 컨테이너로 올려 `/api/item-types`·`/api/payment-methods` 응답과 Redis AOF(`appendonly yes`, `everysec`)를 확인했다.


## 모니터링 (측정 중 응답 시간·서버 상태를 Grafana 한 화면으로)

측정(k6 부하 시험) 때 k6가 본 응답 시간과 앱·DB 풀·JVM·서버 상태를 한 대시보드에서 본다. 구성은 세 조각이다.

| 어디서 | 무엇 | 포트 |
| --- | --- | --- |
| 앱 서버 | 앱의 지표 엔드포인트 `/actuator/prometheus` (관리 포트로 분리, 앱 8080과 다르다) | **8081** |
| 앱 서버 | `node-exporter` (호스트 CPU·메모리·디스크·네트워크, `deploy/docker-compose.yml`에 포함) | **9100** |
| Test Node (k6 서버) | Prometheus (앱·호스트를 5초마다 긁고 k6 결과를 remote write로 받는다. 보존 7일) | **9090** |
| Test Node (k6 서버) | Grafana (대시보드 "티핑 부하 측정"이 자동으로 올라온다) | **3000** |

```bash
# 1) 앱 서버: 이미 올린 compose에 8081과 node-exporter가 들어 있다 (deploy/.env의 MANAGEMENT_PORT 기본 8081)
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
curl localhost:8081/actuator/prometheus | grep tipping_      # 확인

# 2) Test Node: 모니터링 스택
cd deploy/monitoring
cp .env.example .env           # APP_HOST=앱 서버 사설 IP, GRAFANA_ADMIN_PASSWORD를 채운다 (.env는 올리지 않는다)
docker compose --env-file .env up -d
# Prometheus 타깃 확인: http://localhost:9090/targets (tipping-app, node가 UP)
# Grafana: http://<Test Node>:3000  (보기는 비밀번호 없이, 편집은 admin 로그인)

# 3) k6 결과를 같은 화면에 보내기: loadtest/README.md 8절
```

- **보안 그룹**: 8081·9100은 Test Node(Prometheus)에서만 연다. 인터넷에 열지 않는다(지표 엔드포인트에는 JWT가 없다). 9090·3000도 내 IP만 연다. 앱 8080 쪽 인증 규칙은 바뀌지 않았다: 8080의 `/actuator/**`는 401이다.
- 앱 서버와 Test Node가 다른 인스턴스이므로 `APP_HOST`는 같은 VPC의 사설 IP를 쓴다. `MANAGEMENT_PORT`는 앱 포트(8080)와 달라야 한다(같게 하면 지표가 막힌다).
- 앱이 내는 사용자 지표(5초마다 집계 쿼리 2번으로 갱신, 요청 경로에서는 DB를 치지 않는다):

| 지표 | 뜻 |
| --- | --- |
| `tipping_payment_jobs{type,status}` | 결제 작업 수. `type`=HOLD·CAPTURE·RELEASE, `status`=PENDING·SENT·UNKNOWN·SUCCESS·FAIL. PENDING·SENT·UNKNOWN이 쌓이면 결제 작업이 밀리는 것 |
| `tipping_participations{status}` | 참여 수. `SEATED`는 자리를 받고 결제 보류 전(결제 대기), `PAYMENT_PENDING`은 보류 성공 후 마감 대기, `WAITING`은 대기 |
| `tipping_pg_available` | 결제대행사 상태. 1 정상, 0 장애로 결제 진입을 막는 중 |

- 갱신 주기는 `tipping.metrics.refresh-ms`(기본 5000)로 바꾼다. 구현은 `com.tipping.global.metrics.TippingMetrics`.
- 대시보드는 `deploy/monitoring/grafana/dashboards/tipping-load.json`이다. 위쪽 "측정 회차"는 k6 `--tag testid=<회차>` 값이다.

## CI/CD

GitHub Actions 워크플로: `.github/workflows/ci-cd.yml`

- **언제**: `main`·`dev`에 push, `main`을 향한 PR, 수동 실행(`workflow_dispatch`). 같은 브랜치의 이전 실행은 새 실행이 시작되면 취소된다.
- **test**: Java 25(Temurin)로 `./gradlew test`. 서비스 컨테이너로 `mysql:8.4`(호스트 3307, 테스트 DB `tipping_test`는 `docker/mysql-init`으로 생성)와 `redis:7.4`(호스트 6380)를 로컬 `docker-compose.yml`과 같은 버전·포트로 띄운다. 실패하면 `build/reports/tests`를 artifact로 올린다.
- **image**: `main`에서 test가 통과하면 Dockerfile을 빌드해 GHCR에 올린다.
  - 주소: `ghcr.io/<소유자(소문자)>/tipping-backend`
  - 태그: `latest`, 짧은 커밋 해시(예: `sha-1a2b3c4`)
- GHCR 패키지는 처음 올라가면 비공개다. 서버에서 로그인 없이 받으려면 GitHub의 패키지 설정에서 공개로 바꾸거나, 서버에서 `docker login ghcr.io`를 한다.
- 서버 배포(SSH 등)는 클라우드가 정해진 뒤 추가한다.
