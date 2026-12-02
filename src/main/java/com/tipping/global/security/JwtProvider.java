package com.tipping.global.security;

import com.tipping.auth.entity.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;
import java.util.List;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

// Access 토큰 발급·검사. 서버에 상태를 남기지 않아 앱 서버가 2대여도 다시 로그인하지 않는다 (U-02).
@Component
public class JwtProvider {

    private final Key secretKey;
    private final long accessTokenValidity;

    public JwtProvider(@Value("${jwt.secret}") String secret,
                       @Value("${jwt.access-token-validity-seconds}") long accessTokenValiditySeconds) {
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTokenValidity = accessTokenValiditySeconds * 1000;
    }

    public String createAccessToken(Long accountId, Role role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(accountId))
                .claim("role", role.name())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + accessTokenValidity))
                .signWith(secretKey)
                .compact();
    }

    public boolean validate(String token) {
        try {
            parse(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    // principal = 계정 ID(Long). 컨트롤러는 @AuthenticationPrincipal Long accountId로 받는다.
    public Authentication getAuthentication(String token) {
        Claims claims = parse(token);
        Long accountId = Long.valueOf(claims.getSubject());
        String role = claims.get("role", String.class);
        return new UsernamePasswordAuthenticationToken(accountId, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private Claims parse(String token) {
        return Jwts.parser().verifyWith((SecretKey) secretKey).build().parseSignedClaims(token).getPayload();
    }
}
