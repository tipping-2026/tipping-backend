package com.tipping.payment.entity;

import com.tipping.participation.entity.Participation;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

// 승인 보류. 결제창(P-01)이 보류를 만들고 콜백으로 알려 준다. 작업자는 콜백이 안 오면 조회만 한다.
@Entity
@DiscriminatorValue("HOLD")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class HoldJob extends PaymentJob {

    private HoldJob(Participation participation, String methodCode, String key) {
        super(participation, methodCode, key, null);
    }

    public static HoldJob create(Participation participation, String methodCode, int attempt) {
        return new HoldJob(participation, methodCode, "P" + participation.getId() + "-HOLD-" + attempt);
    }

    @Override
    public String requestPath() {
        return "/pg/holds";
    }

    @Override
    public Map<String, Object> requestBody() {
        return Map.of("idempotencyKey", getIdempotencyKey(), "participationId", getParticipation().getId(),
                "amount", getAmount(), "methodCode", getMethodCode());
    }
}
