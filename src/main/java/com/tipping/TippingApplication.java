package com.tipping;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

// 시작 클래스 (프레임워크 필수). BaseTimeEntity의 생성·수정 시각을 채우려고 JPA Auditing을 켠다 (G4).
@EnableJpaAuditing
@SpringBootApplication
public class TippingApplication {

    public static void main(String[] args) {
        SpringApplication.run(TippingApplication.class, args);
    }
}
