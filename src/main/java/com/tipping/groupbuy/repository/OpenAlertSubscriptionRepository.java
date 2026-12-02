package com.tipping.groupbuy.repository;

import com.tipping.groupbuy.entity.OpenAlertSubscription;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OpenAlertSubscriptionRepository extends JpaRepository<OpenAlertSubscription, Long> {

    boolean existsByGroupBuyIdAndAccountId(Long groupBuyId, Long accountId);

    void deleteByGroupBuyIdAndAccountId(Long groupBuyId, Long accountId);

    // 오픈 시각이 지났는데 오픈 알림을 아직 안 보낸 신청
    @Query("SELECT s FROM OpenAlertSubscription s JOIN FETCH s.groupBuy g JOIN FETCH s.account "
            + "WHERE s.openNotifiedAt IS NULL AND g.openAt <= :now ORDER BY s.id")
    List<OpenAlertSubscription> findOpenDue(@Param("now") LocalDateTime now, Pageable page);

    // 오픈이 1분 안으로 다가왔는데 1분 전 알림을 아직 안 보낸 신청
    @Query("SELECT s FROM OpenAlertSubscription s JOIN FETCH s.groupBuy g JOIN FETCH s.account "
            + "WHERE s.soonNotifiedAt IS NULL AND s.openNotifiedAt IS NULL AND g.openAt > :now AND g.openAt <= :limit "
            + "ORDER BY s.id")
    List<OpenAlertSubscription> findSoonDue(@Param("now") LocalDateTime now, @Param("limit") LocalDateTime limit,
            Pageable page);
}
