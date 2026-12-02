package com.tipping.payment.entity;

import com.tipping.participation.entity.Participation;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

// 취소(보류 해제). 참여 취소(U-13), 무산 마감, 늦은 콜백(R3)에서 만든다.
@Entity
@DiscriminatorValue("RELEASE")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReleaseJob extends PaymentJob {

    private ReleaseJob(Participation participation, String methodCode) {
        super(participation, methodCode, "P" + participation.getId() + "-RELEASE-1", participation.getHoldKey());
    }

    public static ReleaseJob create(Participation participation, String methodCode) {
        return new ReleaseJob(participation, methodCode);
    }

    @Override
    public String requestPath() {
        return "/pg/releases";
    }

    @Override
    public Map<String, Object> requestBody() {
        return Map.of("idempotencyKey", getIdempotencyKey(), "holdIdempotencyKey", getHoldKey());
    }
}
