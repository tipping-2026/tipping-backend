package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.tipping.auth.entity.Account;
import com.tipping.auth.entity.Notification;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.service.GroupBuyService;
import com.tipping.itemtype.service.EventTicket;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.payment.dto.PaymentHoldRequest;
import com.tipping.payment.service.ClosingScheduler;
import com.tipping.payment.service.PaymentJobWorker;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// QA-1 확장 증명: 간편결제(EASY)·행사 티켓(EVENT_TICKET)은 새 클래스만 더했는데 목록·등록 검사·결제·마감 확정·후처리까지 따라온다.
class ExtensionFlowTest extends PaymentTestBase {

    @Autowired GroupBuyService groupBuyService;
    @Autowired EventTicket eventTicket;
    @Autowired ClosingScheduler closingScheduler;
    @Autowired PaymentJobWorker worker;
    @Autowired NotificationRepository notificationRepository;
    @Autowired FollowUpRecordRepository followUpRecordRepository;

    private GroupBuyCreateRequest ticketRequest(Map<String, String> itemValues) {
        LocalDateTime open = LocalDateTime.now().minusMinutes(1);
        return new GroupBuyCreateRequest("연말 공연 티켓", "행사 티켓 공동구매", 20000, "EVENT_TICKET", 1, 3, open,
                open.plusDays(7), itemValues);
    }

    @Test
    @DisplayName("카탈로그에 새 종류·새 수단이 코드 수정 없이 나타난다")
    void catalogShowsNewImplementations() throws Exception {
        mvc.perform(get("/api/item-types"))
                .andExpect(jsonPath("$.data[?(@.code=='EVENT_TICKET')].name").value("행사 티켓"))
                .andExpect(jsonPath("$.data[?(@.code=='EVENT_TICKET')].inputFields[0].name").value("eventAt"))
                .andExpect(jsonPath("$.data[?(@.code=='EVENT_TICKET')].inputFields[0].inputBy").value("ADMIN"));
        mvc.perform(get("/api/payment-methods"))
                .andExpect(jsonPath("$.data[?(@.code=='EASY')].name").value("간편결제"));
    }

    @Test
    @DisplayName("공구 등록 때 행사 일시(관리자 입력)가 필수로 검사된다")
    void registrationRequiresEventAt() {
        assertThatThrownBy(() -> groupBuyService.register(ticketRequest(Map.of()))).isInstanceOf(BusinessException.class);
        assertThat(groupBuyService.register(ticketRequest(Map.of("eventAt", "2026-12-31T19:00:00")))).isNotNull();
    }

    @Test
    @DisplayName("간편결제로 보류 → 마감 성사 → 확정 작업이 EASY로 PG에 가고, 행사 티켓 입장 코드가 알림으로 온다(한 번만)")
    void easyPaymentAndEventTicketEndToEnd() {
        Long groupBuyId = groupBuyService.register(ticketRequest(Map.of("eventAt", "2026-12-31T19:00:00")));
        Account a = account();
        participationService.join(a.getId(), groupBuyId);
        Participation p = participationRepository.findByGroupBuyIdAndAccountId(groupBuyId, a.getId()).orElseThrow();

        String key = paymentService.requestHold(a.getId(), p.getId(), new PaymentHoldRequest("EASY", Map.of())).orderId();
        callback(key, p.getId(), "SUCCESS");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);

        jdbc.update("UPDATE group_buy SET close_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), groupBuyId);
        closingScheduler.closeDue();
        assertThat(jdbc.queryForObject("SELECT method_code FROM payment_job WHERE job_type = 'CAPTURE'", String.class))
                .isEqualTo("EASY");
        worker.pollAndRun();

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(PG.requestsTo("/pg/captures")).hasSize(1);
        assertThat(followUpRecordRepository.findAll()).hasSize(1).allSatisfy(r -> {
            assertThat(r.getItemTypeCode()).isEqualTo("EVENT_TICKET");
            assertThat(r.getStatus()).isEqualTo("DONE");
        });
        List<Notification> tickets = notificationRepository.findAll().stream()
                .filter(n -> "FOLLOW_UP".equals(n.getType())).toList();
        assertThat(tickets).hasSize(1);
        String message = tickets.get(0).getMessage();
        assertThat(message).contains("입장 코드: EVT-" + p.getId() + "-").contains("2026-12-31T19:00:00");
        String code = message.substring(message.indexOf("EVT-"), message.indexOf(' ', message.indexOf("EVT-")));
        assertThat(eventTicket.isValidCode(code)).isTrue();
        assertThat(eventTicket.isValidCode("EVT-" + p.getId() + "-000000000000")).isFalse();
        assertThat(eventTicket.isValidCode("EVT-9999-" + code.substring(code.lastIndexOf('-') + 1))).isFalse();

        // 후처리는 한 번만: 다시 불러도 기록·알림이 늘지 않는다
        groupBuyService.confirmFollowUp(p.getId());
        assertThat(followUpRecordRepository.count()).isEqualTo(1);
        assertThat(notificationRepository.findAll().stream().filter(n -> "FOLLOW_UP".equals(n.getType()))).hasSize(1);
    }
}
