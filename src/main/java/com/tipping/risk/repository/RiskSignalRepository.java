package com.tipping.risk.repository;

import com.tipping.risk.entity.RiskSignal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RiskSignalRepository extends JpaRepository<RiskSignal, Long> {

    boolean existsByAccountIdAndGroupBuyIdAndDeviceIdAndType(Long accountId, Long groupBuyId, String deviceId, String type);

    // 이 공구 상세에 같은 기기로 접속한 서로 다른 계정 수
    @Query("SELECT COUNT(DISTINCT s.accountId) FROM RiskSignal s WHERE s.groupBuyId = :groupBuyId AND s.deviceId = :deviceId")
    long countAccountsByDevice(@Param("groupBuyId") Long groupBuyId, @Param("deviceId") String deviceId);
}
