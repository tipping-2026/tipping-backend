package com.tipping.payment.service;

import com.tipping.payment.client.PgProperties;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

// 티핑이 PG에 보내는 호출의 합계 상한(초당 20건). 작업자 둘이 같이 쓴다. 호출 사이 간격을 일정하게 벌린다.
@Component
public class PgRateLimiter {

    private final long intervalNanos;
    private long nextFree = System.nanoTime();

    public PgRateLimiter(PgProperties properties) {
        this.intervalNanos = TimeUnit.SECONDS.toNanos(1) / Math.max(1, properties.getCallsPerSecond());
    }

    public void acquire() throws InterruptedException {
        long waitNanos;
        synchronized (this) {
            long now = System.nanoTime();
            long start = Math.max(now, nextFree);
            nextFree = start + intervalNanos;
            waitNanos = start - now;
        }
        if (waitNanos > 0) {
            TimeUnit.NANOSECONDS.sleep(waitNanos);
        }
    }
}
