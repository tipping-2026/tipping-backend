package com.tipping.auth.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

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

    // 회원가입은 항상 USER. 관리자 계정은 미리 발급한다 (data.sql).
    public static Account create(String email, String encodedPassword, String name) {
        Account account = new Account();
        account.email = email;
        account.password = encodedPassword;
        account.name = name;
        account.role = Role.USER;
        return account;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
