package com.tipping.itemtype.repository;

import com.tipping.itemtype.entity.FollowUpRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FollowUpRecordRepository extends JpaRepository<FollowUpRecord, Long> {

    boolean existsByParticipationId(Long participationId);
}
