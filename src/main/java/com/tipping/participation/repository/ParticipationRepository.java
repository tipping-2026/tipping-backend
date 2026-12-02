package com.tipping.participation.repository;

import com.tipping.participation.entity.Participation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParticipationRepository extends JpaRepository<Participation, Long> {

    Optional<Participation> findByGroupBuyIdAndAccountId(Long groupBuyId, Long accountId);
}
