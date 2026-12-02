package com.tipping.participation.repository;

import com.tipping.participation.entity.FollowUpRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FollowUpRecordRepository extends JpaRepository<FollowUpRecord, Long> {

    boolean existsByParticipationId(Long participationId);
}
