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
docker exec tipping-mysql mysql -uroot -plocal-root-pw tipping -e "DELETE FROM participation; DELETE FROM group_buy WHERE id > 4; DELETE FROM account WHERE id > 6; UPDATE group_buy SET remaining_seats = capacity;"
docker exec tipping-redis redis-cli FLUSHDB
```

## 구조

`com.tipping.{global, auth, groupbuy, itemtype, participation, risk}` 아래 `controller → dto → service → repository → entity`.
참여하기: `JoinPolicy.check` → Redis Lua 한 번(`scripts/enqueue.lua`: 계정당 1건·순번·자리 차감) → 자리를 받았으면 DB 조건부 UPDATE + 참여 저장(한 트랜잭션) → 실패하면 Redis 자리를 되돌림(R1).
