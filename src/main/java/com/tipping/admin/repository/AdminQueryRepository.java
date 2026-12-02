package com.tipping.admin.repository;

import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import com.tipping.payment.entity.PaymentJob;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

// 관리자 조회 전용 (admin). 공구·참여·결제 작업·계정 테이블을 읽기만 한다.
@Repository
@RequiredArgsConstructor
public class AdminQueryRepository {

    private final EntityManager em;

    public List<GroupBuy> findGroupBuys() {
        return em.createQuery("SELECT g FROM GroupBuy g ORDER BY g.id DESC", GroupBuy.class).getResultList();
    }

    public Optional<GroupBuy> findGroupBuy(Long id) {
        return Optional.ofNullable(em.find(GroupBuy.class, id));
    }

    // 자리를 확보한 참여 전부(상태 무관), 순번 순. 이름은 계정에서 함께 읽는다.
    public List<Participation> findParticipants(Long groupBuyId) {
        return em.createQuery("SELECT p FROM Participation p JOIN FETCH p.account WHERE p.groupBuy.id = :id "
                + "ORDER BY p.queueNo", Participation.class).setParameter("id", groupBuyId).getResultList();
    }

    // 마감 일괄 처리 작업(확정·해제) 진행: 마감 시각 이후에 만든 작업만 센다(마감 전 참여 취소의 해제 작업은 뺀다).
    // 완료 = SUCCESS·FAIL / 남음 = 아직 안 보낸 PENDING / 재시도 = 시도했는데 끝나지 않은 것(SENT·UNKNOWN·재시도 대기)
    public ClosingJobCounts countClosingJobs(Long groupBuyId, LocalDateTime since) {
        List<Object[]> rows = em.createQuery("SELECT j.status, CASE WHEN j.attempts > 0 THEN 1 ELSE 0 END, COUNT(j), MAX(j.updatedAt) "
                + "FROM PaymentJob j WHERE j.participation.groupBuy.id = :id AND TYPE(j) IN (CaptureJob, ReleaseJob) "
                + "AND j.createdAt >= :since GROUP BY j.status, CASE WHEN j.attempts > 0 THEN 1 ELSE 0 END", Object[].class)
                .setParameter("id", groupBuyId).setParameter("since", since).getResultList();
        long done = 0;
        long left = 0;
        long retrying = 0;
        LocalDateTime updated = null;
        for (Object[] r : rows) {
            String status = String.valueOf(r[0]);
            boolean attempted = ((Number) r[1]).intValue() == 1;
            long n = ((Number) r[2]).longValue();
            if ("SUCCESS".equals(status) || "FAIL".equals(status)) {
                done += n;
            } else if ("PENDING".equals(status) && !attempted) {
                left += n;
            } else {
                retrying += n;
            }
            LocalDateTime at = (LocalDateTime) r[3];
            if (at != null && (updated == null || at.isAfter(updated))) {
                updated = at;
            }
        }
        return new ClosingJobCounts(done, left, retrying, updated);
    }

    // 이름·이메일의 일부로 찾은 계정의 결제 작업, 계정별로 시간순
    public List<PaymentJob> findPaymentJobs(String keyword, int limit) {
        String like = "%" + keyword.toLowerCase() + "%";
        return em.createQuery("SELECT j FROM PaymentJob j JOIN FETCH j.participation p JOIN FETCH p.account a "
                + "JOIN FETCH p.groupBuy g WHERE LOWER(a.name) LIKE :like OR LOWER(a.email) LIKE :like "
                + "ORDER BY a.id, j.createdAt, j.id", PaymentJob.class)
                .setParameter("like", like).setMaxResults(limit).getResultList();
    }

    public record ClosingJobCounts(long done, long left, long retrying, LocalDateTime updatedAt) {
    }
}
