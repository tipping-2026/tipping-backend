package com.tipping.payment;

import org.springframework.test.context.TestPropertySource;

// 다시 참여하기 테스트를 DB 대기열(A안, tipping.queue=db)로도 돈다. Redis 구현과 같은 결과여야 한다.
@TestPropertySource(properties = "tipping.queue=db")
class RejoinDbQueueTest extends RejoinTest {
}
