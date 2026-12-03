package com.tipping.auth.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.Hibernate;

@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Account extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    // 알림은 계정의 부분(Aggregation): 그 계정 알림함에서만 쓰이고 계정과 함께 없어진다.
    @OneToMany(mappedBy = "account", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Notification> notifications = new ArrayList<>();

    // 회원가입은 항상 USER. 관리자 계정은 미리 발급한다 (data.sql).
    public static Account create(String email, String encodedPassword, String name) {
        Account account = new Account();
        account.email = email;
        account.password = encodedPassword;
        account.name = name;
        account.role = Role.USER;
        return account;
    }

    // 계정이 알림을 만든다. 저장은 호출하는 쪽이 NotificationRepository로 한다.
    public Notification notify(String type, String message) {
        return notify(type, message, null);
    }

    public Notification notify(String type, String message, Long groupBuyId) {
        Notification notification = new Notification(this, type, message, groupBuyId);
        if (Hibernate.isInitialized(notifications)) {
            notifications.add(notification);
        }
        return notification;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
