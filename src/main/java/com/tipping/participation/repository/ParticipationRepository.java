package com.tipping.participation.repository;

import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ParticipationRepository extends JpaRepository<Participation, Long> {

    // 이 공구에서 이 계정의 가장 최근 참여(끝난 뒤 다시 참여했으면 새 행)
    Optional<Participation> findFirstByGroupBuyIdAndAccountIdOrderByIdDesc(Long groupBuyId, Long accountId);

    default Optional<Participation> findByGroupBuyIdAndAccountId(Long groupBuyId, Long accountId) {
        return findFirstByGroupBuyIdAndAccountIdOrderByIdDesc(groupBuyId, accountId);
    }

    // 지금 줄 항목(순번)에 해당하는 참여. 순번은 참여마다 다르다.
    Optional<Participation> findByGroupBuyIdAndAccountIdAndQueueNo(Long groupBuyId, Long accountId, long queueNo);

    @Query("""
            select p.status from Participation p
            where p.groupBuy.id = :groupBuyId and p.account.id = :accountId and p.queueNo = :queueNo
            """)
    Optional<ParticipationStatus> findQueueEntryStatus(@Param("groupBuyId") Long groupBuyId,
                                                      @Param("accountId") Long accountId,
                                                      @Param("queueNo") long queueNo);

    @EntityGraph(attributePaths = "groupBuy")
    Optional<Participation> findWithGroupBuyByIdAndAccountId(Long id, Long accountId);

    @EntityGraph(attributePaths = "groupBuy")
    Optional<Participation> findWithGroupBuyById(Long id);

    @EntityGraph(attributePaths = "groupBuy")
    List<Participation> findByAccountIdOrderByIdDesc(Long accountId);

    long countByGroupBuyIdAndPromotedAtAfter(Long groupBuyId, LocalDateTime after);

    List<Participation> findByGroupBuyIdAndStatus(Long groupBuyId, ParticipationStatus status);

    List<Participation> findByStatusAndPayDeadlineBefore(ParticipationStatus status, LocalDateTime time, Pageable page);

    long countByGroupBuyIdAndStatusInAndConfirmedAtLessThanEqual(Long groupBuyId,
            Collection<ParticipationStatus> statuses, LocalDateTime confirmedAt);

    @Query("select p.groupBuy.id from Participation p where p.id = :id")
    Optional<Long> findGroupBuyId(@Param("id") Long id);

    // 상태 전이는 조건부 UPDATE 한 번으로 한다. 반환 0이면 이미 다른 상태라 아무것도 바꾸지 않은 것이다 (R3).
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Participation p SET p.status = :to, p.updatedAt = :now WHERE p.id = :id AND p.status IN :from")
    int transition(@Param("id") Long id, @Param("from") Collection<ParticipationStatus> from,
            @Param("to") ParticipationStatus to, @Param("now") LocalDateTime now);

    // 결제 보류 성공: SEATED일 때만 PAYMENT_PENDING (늦은 콜백이면 0)
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Participation p SET p.status = :to, p.pgTxId = :pgTxId, p.confirmedAt = :now, p.updatedAt = :now "
            + "WHERE p.id = :id AND p.status = :from")
    int confirmHold(@Param("id") Long id, @Param("from") ParticipationStatus from,
            @Param("to") ParticipationStatus to, @Param("pgTxId") String pgTxId, @Param("now") LocalDateTime now);

    // 무산 마감으로 보류가 풀린 참여: 환불 완료 표시
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Participation p SET p.status = :to, p.refunded = true, p.updatedAt = :now "
            + "WHERE p.id = :id AND p.status = :from")
    int refund(@Param("id") Long id, @Param("from") ParticipationStatus from,
            @Param("to") ParticipationStatus to, @Param("now") LocalDateTime now);

    // PG 장애로 멈춘 시간만큼 결제 기한을 뒤로 민다 (U-09). 장애 중에 자리를 받은 사람은 그 뒤 시간만 민다.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE participation SET pay_deadline = DATE_ADD(pay_deadline, INTERVAL "
            + "TIMESTAMPDIFF(SECOND, GREATEST(seated_at, :from), :to) SECOND) "
            + "WHERE status = 'SEATED' AND seated_at < :to AND pay_deadline IS NOT NULL", nativeQuery = true)
    int extendPayDeadlines(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
