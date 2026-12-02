package com.tipping.payment;

import org.springframework.test.context.TestPropertySource;

// 대기열 계약 테스트를 DB 대기열(A안, tipping.queue=db)로 돈다 (QA-2 비교).
@TestPropertySource(properties = "tipping.queue=db")
class WaitingQueueContractDbTest extends WaitingQueueContractTest {
}
