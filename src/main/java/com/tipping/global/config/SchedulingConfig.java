package com.tipping.global.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// 예약 작업(결제 작업자, 만료, 마감, 입장 워커) 스위치. 테스트는 꺼 두고 메서드를 직접 부른다.
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "tipping.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
