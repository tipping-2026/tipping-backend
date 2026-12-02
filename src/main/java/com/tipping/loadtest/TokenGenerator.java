package com.tipping.loadtest;

import com.tipping.auth.entity.Role;
import com.tipping.global.security.JwtProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

// 측정용 토큰 생성기 (스프링 없이 실행). 앱과 같은 비밀·같은 방식으로 계정 id 범위의 JWT를 한 줄에 하나씩 파일로 쓴다.
// 사용: ./gradlew generateTokens -Pfrom=1001 -Pto=3000 -Pout=loadtest/tokens.txt
// 환경변수: JWT_SECRET(앱과 같은 값), JWT_ACCESS_TOKEN_SECONDS(기본 86400)
public final class TokenGenerator {

    private static final String DEV_SECRET = "local-dev-only-secret-key-change-me-0123456789";

    private TokenGenerator() {
    }

    public static void main(String[] args) throws IOException {
        long from = Long.parseLong(args[0]);
        long to = Long.parseLong(args[1]);
        Path out = Path.of(args[2]);
        String secret = System.getenv().getOrDefault("JWT_SECRET", DEV_SECRET);
        long seconds = Long.parseLong(System.getenv().getOrDefault("JWT_ACCESS_TOKEN_SECONDS", "86400"));
        JwtProvider provider = new JwtProvider(secret, seconds);
        List<String> tokens = new ArrayList<>();
        for (long id = from; id <= to; id++) {
            tokens.add(provider.createAccessToken(id, Role.USER));
        }
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Files.write(out, tokens, StandardCharsets.UTF_8);
        System.out.println(tokens.size() + "개 토큰을 " + out + "에 썼다 (계정 id " + from + "~" + to + ", 유효 " + seconds + "초)");
    }
}
