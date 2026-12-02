package com.tipping.auth.repository;

import com.tipping.auth.entity.Notification;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByIdGreaterThan(Long lastId);

    List<Notification> findByAccountIdOrderByIdDesc(Long accountId);
}
