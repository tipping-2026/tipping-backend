package com.tipping.auth.repository;

import com.tipping.auth.entity.Notification;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByIdGreaterThan(Long lastId);

    List<Notification> findByAccountIdOrderByIdDesc(Long accountId);

    List<Notification> findByAccountIdOrderByIdDesc(Long accountId, Pageable page);

    long countByAccountIdAndReadAtIsNull(Long accountId);

    Optional<Notification> findByIdAndAccountId(Long id, Long accountId);

    // 읽지 않은 알림을 모두 읽음으로 (U-14)
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.readAt = :now, n.updatedAt = :now WHERE n.account.id = :accountId AND n.readAt IS NULL")
    int markAllRead(@Param("accountId") Long accountId, @Param("now") LocalDateTime now);
}
