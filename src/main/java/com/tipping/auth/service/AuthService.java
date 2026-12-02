package com.tipping.auth.service;

import com.tipping.auth.dto.LoginRequest;
import com.tipping.auth.dto.SignupRequest;
import com.tipping.auth.dto.TokenResponse;
import com.tipping.auth.entity.Account;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.security.JwtProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final PasswordEncoder passwordEncoder;
    private final AccountRepository accountRepository;
    private final JwtProvider jwtProvider;

    // 회원가입: 이메일 중복 확인 → 암호화 → Account.create → 저장
    @Transactional
    public void signup(SignupRequest req) {
        if (accountRepository.existsByEmail(req.email())) {
            throw new BusinessException(AuthErrorCode.DUPLICATE_EMAIL);
        }
        accountRepository.save(Account.create(req.email(), passwordEncoder.encode(req.password()), req.name()));
    }

    // 로그인: findByEmail → matches → Access 토큰 발급
    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest req) {
        Account account = accountRepository.findByEmail(req.email())
                .orElseThrow(() -> new BusinessException(AuthErrorCode.INVALID_CREDENTIALS));
        if (!passwordEncoder.matches(req.password(), account.getPassword())) {
            throw new BusinessException(AuthErrorCode.INVALID_CREDENTIALS);
        }
        return new TokenResponse(jwtProvider.createAccessToken(account.getId(), account.getRole()), account.getRole());
    }
}
