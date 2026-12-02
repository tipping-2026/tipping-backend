-- 시연 데이터 (로컬 개발용). 서버를 다시 켜도 같은 id는 다시 넣지 않는다(INSERT IGNORE).
-- 모든 계정의 비밀번호: password1!

INSERT IGNORE INTO account (id, email, password, name, role, created_at, updated_at) VALUES
 (1, 'admin@tipping.dev', '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK', '학생회 관리자', 'ADMIN', NOW(), NOW()),
 (2, 'user1@tipping.dev', '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK', '김재학', 'USER', NOW(), NOW()),
 (3, 'user2@tipping.dev', '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK', '이재학', 'USER', NOW(), NOW()),
 (4, 'user3@tipping.dev', '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK', '박재학', 'USER', NOW(), NOW()),
 (5, 'user4@tipping.dev', '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK', '최재학', 'USER', NOW(), NOW()),
 (6, 'user5@tipping.dev', '$2a$10$Mmm4OStxOLFyNEM08szIkOfeiugJG.UEiu6SijuelXLDmLIjo9BpK', '정재학', 'USER', NOW(), NOW());

INSERT IGNORE INTO group_buy (id, name, description, price, item_type_code, item_values, target_count, capacity, remaining_seats, open_at, close_at, created_at, updated_at) VALUES
 (1, '학과 후드티 공동구매', '학과 로고 후드티. 목표 30명이 모이면 제작한다.', 39000, 'GENERAL', '{}', 30, 50, 50, NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 30 DAY, NOW(), NOW()),
 (2, '한정판 학교 텀블러 (정원 3명)', '정원이 3명뿐이라 넷째부터는 대기 순번을 받는다.', 15000, 'GENERAL', '{}', 2, 3, 3, NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 30 DAY, NOW(), NOW()),
 (3, '학생회 굿즈 키링 (오픈 예정)', '아직 오픈 전이라 참여하면 거절된다.', 5000, 'GENERAL', '{}', 10, 100, 100, NOW() + INTERVAL 30 DAY, NOW() + INTERVAL 60 DAY, NOW(), NOW()),
 (4, '졸업앨범 공동구매 (마감)', '이미 마감된 공구.', 45000, 'GENERAL', '{}', 20, 40, 40, NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 1 DAY, NOW(), NOW());
