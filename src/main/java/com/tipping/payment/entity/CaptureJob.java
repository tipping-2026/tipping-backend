package com.tipping.payment.entity;

import com.tipping.participation.entity.Participation;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

// 매입(확정). 공구가 성사되어 마감할 때 참여마다 한 건.
@Entity
@DiscriminatorValue("CAPTURE")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CaptureJob extends PaymentJob {

    private CaptureJob(Participation participation, String methodCode) {
        super(participation, methodCode, "P" + participation.getId() + "-CAPTURE-1", participation.getHoldKey());
    }

    public static CaptureJob create(Participation participation, String methodCode) {
        return new CaptureJob(participation, methodCode);
    }

    @Override
    public String requestPath() {
        return "/pg/captures";
    }

    @Override
    public Map<String, Object> requestBody() {
        return Map.of("idempotencyKey", getIdempotencyKey(), "holdIdempotencyKey", getHoldKey(), "amount", getAmount());
    }
}
