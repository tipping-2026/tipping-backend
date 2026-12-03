package com.tipping.participation.repository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

// 참여 테이블의 (공구, 계정) UNIQUE 인덱스를 치운다. 끝난 참여는 기록으로 남기고 다시 참여하면 새 행을 만들기 때문이다.
// ddl-auto=update는 이미 만들어진 UNIQUE를 지우지 않으므로 시작할 때 한 번 정리한다(없으면 아무것도 안 한다).
// 지우기 전에 같은 열의 일반 인덱스(Participation의 @Index)가 있는지 확인한다: 공구 FK가 인덱스를 필요로 한다.
@Slf4j
@Component
@RequiredArgsConstructor
public class ParticipationSchemaMigration implements ApplicationRunner {

    private static final String INDEX_COLUMNS = "SELECT INDEX_NAME FROM information_schema.STATISTICS "
            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'participation' AND INDEX_NAME <> 'PRIMARY' "
            + "AND NON_UNIQUE = ? GROUP BY INDEX_NAME "
            + "HAVING GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) = 'group_buy_id,account_id'";

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        try {
            List<String> unique = jdbc.queryForList(INDEX_COLUMNS, String.class, 0);
            if (unique.isEmpty()) {
                return;
            }
            if (jdbc.queryForList(INDEX_COLUMNS, String.class, 1).isEmpty()) {
                log.warn("참여 테이블에 (공구, 계정) 일반 인덱스가 없어 UNIQUE 인덱스를 지우지 않는다");
                return;
            }
            for (String name : unique) {
                jdbc.execute("ALTER TABLE participation DROP INDEX `" + name + "`");
                log.info("참여 테이블의 (공구, 계정) UNIQUE 인덱스 {}를 지웠다", name);
            }
        } catch (DataAccessException e) {
            log.error("참여 테이블 UNIQUE 인덱스 정리 실패: 재참여가 막힐 수 있다", e);
        }
    }
}
