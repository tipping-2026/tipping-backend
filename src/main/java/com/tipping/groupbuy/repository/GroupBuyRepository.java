package com.tipping.groupbuy.repository;

import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import java.time.LocalDateTime;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GroupBuyRepository extends JpaRepository<GroupBuy, Long> {

    // 상태는 시각으로 정해지므로(GroupBuy.statusAt) 조회 시점 기준으로 거른다. null이면 전부.
    default List<GroupBuy> findByStatus(GroupBuyStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return findAll().stream()
                .filter(g -> status == null || g.statusAt(now) == status)
                .toList();
    }

    // R1: 남은 자리가 있을 때만 줄인다. 반환 0이면 자리가 없다.
    @Modifying(clearAutomatically = true)
    @Query("UPDATE GroupBuy g SET g.remainingSeats = g.remainingSeats - 1 WHERE g.id = :id AND g.remainingSeats > 0")
    int decreaseSeat(@Param("id") Long id);

    // 자리를 반납한다 (정원을 넘지 않을 때만). 취소·포기·만료·결제 실패 모두 이 한 곳으로 온다 (R1).
    @Modifying(clearAutomatically = true)
    @Query("UPDATE GroupBuy g SET g.remainingSeats = g.remainingSeats + 1 WHERE g.id = :id AND g.remainingSeats < g.capacity")
    int increaseSeat(@Param("id") Long id);

    // 오픈이 (from, to] 안인 공구 (오픈 1분 전 위험 판정 대상)
    @Query("SELECT g.id FROM GroupBuy g WHERE g.openAt > :from AND g.openAt <= :to ORDER BY g.id")
    List<Long> findIdsOpeningBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    // 마감 시각이 지났는데 아직 처리를 시작하지 않은 공구
    @Query("SELECT g.id FROM GroupBuy g WHERE g.closeAt <= :now AND g.closingResult IS NULL ORDER BY g.id")
    List<Long> findIdsDueForClosing(@Param("now") LocalDateTime now);

    // 확정·환불 작업이 도는 중인 공구
    @Query("SELECT g.id FROM GroupBuy g WHERE g.closingResult IS NOT NULL AND g.closedAt IS NULL ORDER BY g.id")
    List<Long> findIdsClosingInProgress();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM GroupBuy g WHERE g.id = :id")
    Optional<GroupBuy> findByIdForUpdate(@Param("id") Long id);
}
