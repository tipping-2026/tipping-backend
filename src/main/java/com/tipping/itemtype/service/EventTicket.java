package com.tipping.itemtype.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.itemtype.dto.InputField;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.push.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// 추가 예시 물품 종류 (QA-1): 행사 티켓. 이 클래스 하나만 더하면 종류 목록·공구 등록 검사·확정 후 안내가 따라온다.
// 입력 항목: 행사 일시(관리자). 확정 후 안내: 입장 코드를 발급해 알림으로 보낸다.
// 입장 코드는 참여 ID에서 HMAC으로 만든다(저장하지 않고 다시 계산해 검증). FollowUpRecord에는 처리 기록(DONE)만 남는다.
@Component
public class EventTicket extends BaseItemType {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final NotificationService notificationService;
    private final String secret;

    public EventTicket(FollowUpRecordRepository followUpRecordRepository, NotificationService notificationService,
                       @Value("${tipping.ticket.secret:dev-only-ticket-secret-change-me}") String secret) {
        super(followUpRecordRepository);
        this.notificationService = notificationService;
        this.secret = secret;
    }

    @Override
    public String code() {
        return "EVENT_TICKET";
    }

    @Override
    public String name() {
        return "행사 티켓";
    }

    @Override
    public List<InputField> inputFields() {
        return List.of(new InputField("eventAt", "행사 일시", "ADMIN", "DATETIME", null, true));
    }

    // 훅: 입장 코드를 발급해 참여자에게 알린다
    @Override
    protected void runFollowUp(Participation participation) {
        String eventAt = eventAt(participation.getGroupBuy().getItemValues());
        notificationService.notify(participation.getAccount().getId(), "FOLLOW_UP",
                "입장 코드: " + issueCode(participation.getId()) + (eventAt == null ? "" : " (행사 일시: " + eventAt + ")")
                        + " — " + participation.getGroupBuy().getName(), participation.getGroupBuy().getId());
    }

    // 참여 ID로 만든 입장 코드 (QR에 담는 값)
    public String issueCode(long participationId) {
        return "EVT-" + participationId + "-" + hmac(String.valueOf(participationId)).substring(0, 12).toUpperCase();
    }

    // 입장 코드를 다시 계산해 맞는지 본다
    public boolean isValidCode(String code) {
        if (code == null || !code.startsWith("EVT-")) {
            return false;
        }
        int dash = code.indexOf('-', 4);
        if (dash < 0) {
            return false;
        }
        try {
            return issueCode(Long.parseLong(code.substring(4, dash))).equals(code);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String hmac(String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(("ticket:" + secret).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC 계산 실패", e);
        }
    }

    private static String eventAt(String itemValuesJson) {
        try {
            Map<String, String> values = itemValuesJson == null ? Map.of()
                    : JSON.readValue(itemValuesJson, new TypeReference<>() { });
            return values.get("eventAt");
        } catch (Exception e) {
            return null;
        }
    }
}
