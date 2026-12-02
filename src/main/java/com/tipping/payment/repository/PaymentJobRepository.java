package com.tipping.payment.repository;

import com.tipping.payment.entity.HoldJob;
import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentJobRepository extends JpaRepository<PaymentJob, Long> {

    boolean existsByIdempotencyKey(String idempotencyKey);

    @EntityGraph(attributePaths = "participation")
    Optional<PaymentJob> findWithParticipationById(Long id);

    @EntityGraph(attributePaths = "participation")
    Optional<PaymentJob> findWithParticipationByIdempotencyKey(String idempotencyKey);

    @Query("SELECT j FROM HoldJob j WHERE j.participation.id = :participationId ORDER BY j.id DESC")
    List<HoldJob> findHoldJobs(@Param("participationId") Long participationId);

    // 마감 확정·환불 작업이 아직 끝나지 않은 수 (A-05 진행, 마감 종료 판단)
    @Query("SELECT COUNT(j) FROM PaymentJob j WHERE j.participation.groupBuy.id = :groupBuyId "
            + "AND TYPE(j) IN (CaptureJob, ReleaseJob) AND j.status IN :statuses")
    long countClosingJobs(@Param("groupBuyId") Long groupBuyId, @Param("statuses") Collection<PaymentResult> statuses);

    // 확정·해제 작업을 집는다. 짧은 트랜잭션 안에서 부르고, 집은 작업은 바로 SENT로 바꾼다. 잠긴 행은 건너뛴다(SKIP LOCKED).
    @Query(value = "SELECT * FROM payment_job WHERE job_type IN ('CAPTURE', 'RELEASE') AND status = 'PENDING' "
            + "AND next_run_at <= :now ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<PaymentJob> lockNextPending(@Param("now") LocalDateTime now, @Param("limit") int limit);

    // 재조회할 작업: 결과 모름 먼저, 오래 SENT에 머문 것(작업자가 죽음), 콜백이 안 온 보류
    @Query(value = "SELECT * FROM payment_job WHERE "
            + "(status = 'UNKNOWN' AND (checked_at IS NULL OR checked_at <= :unknownBefore)) "
            + "OR (status = 'SENT' AND sent_at <= :staleBefore) "
            + "OR (job_type = 'HOLD' AND status = 'PENDING' AND created_at <= :holdBefore "
            + "AND (checked_at IS NULL OR checked_at <= :holdCheckedBefore)) "
            + "ORDER BY CASE status WHEN 'UNKNOWN' THEN 0 WHEN 'SENT' THEN 1 ELSE 2 END, id "
            + "LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<PaymentJob> lockNeedingRequery(@Param("unknownBefore") LocalDateTime unknownBefore,
            @Param("staleBefore") LocalDateTime staleBefore, @Param("holdBefore") LocalDateTime holdBefore,
            @Param("holdCheckedBefore") LocalDateTime holdCheckedBefore, @Param("limit") int limit);
}
