package com.tipping.risk.repository;

import com.tipping.risk.entity.RiskGrade;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RiskGradeRepository extends JpaRepository<RiskGrade, Long> {

    Optional<RiskGrade> findByAccountIdAndGroupBuyId(Long accountId, Long groupBuyId);

    long countByGroupBuyId(Long groupBuyId);

    // 오픈 1분 전 판정. 의심 계정에만 한 번에 행을 만든다(INSERT IGNORE: 이미 등급이 있으면(예: VERIFIED) 그대로 둔다).
    // 이유가 겹치면 먼저 들어간 것이 이긴다. 행이 없는 계정은 NORMAL이다.
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT IGNORE INTO risk_grade (account_id, group_buy_id, status, reasons, created_at, updated_at) "
            + "SELECT DISTINCT s.account_id, :groupBuyId, 'SUSPECT', 'SHARED_DEVICE', NOW(6), NOW(6) FROM risk_signal s "
            + "JOIN (SELECT device_id FROM risk_signal WHERE group_buy_id = :groupBuyId AND type = 'VISIT' "
            + "GROUP BY device_id HAVING COUNT(DISTINCT account_id) >= :threshold) d ON d.device_id = s.device_id "
            + "WHERE s.group_buy_id = :groupBuyId AND s.type = 'VISIT'", nativeQuery = true)
    int markSharedDeviceSuspects(@Param("groupBuyId") Long groupBuyId, @Param("threshold") int threshold);

    // 같은 분에 가입한 계정이 threshold개 이상이면 몰림으로 본다 (최근 since 이후 가입만)
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT IGNORE INTO risk_grade (account_id, group_buy_id, status, reasons, created_at, updated_at) "
            + "SELECT a.id, :groupBuyId, 'SUSPECT', 'BURST_SIGNUP', NOW(6), NOW(6) FROM account a "
            + "JOIN (SELECT DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS bucket FROM account WHERE role = 'USER' "
            + "AND created_at >= :since GROUP BY bucket HAVING COUNT(*) >= :threshold) b "
            + "ON DATE_FORMAT(a.created_at, '%Y-%m-%d %H:%i') = b.bucket WHERE a.role = 'USER'", nativeQuery = true)
    int markBurstSignupSuspects(@Param("groupBuyId") Long groupBuyId, @Param("since") LocalDateTime since,
            @Param("threshold") int threshold);

    // 이 공구 상세 화면에 한 번도 들어오지 않은 계정(API를 바로 부르는 계정)
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT IGNORE INTO risk_grade (account_id, group_buy_id, status, reasons, created_at, updated_at) "
            + "SELECT a.id, :groupBuyId, 'SUSPECT', 'NO_VISIT', NOW(6), NOW(6) FROM account a WHERE a.role = 'USER' "
            + "AND NOT EXISTS (SELECT 1 FROM risk_signal s WHERE s.account_id = a.id AND s.group_buy_id = :groupBuyId "
            + "AND s.type = 'VISIT')", nativeQuery = true)
    int markNoVisitSuspects(@Param("groupBuyId") Long groupBuyId);
}
