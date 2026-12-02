package com.tipping.groupbuy.repository;

import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
