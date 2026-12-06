package com.microCrm.backend.repository;

import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.enums.DealStage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DealRepository extends JpaRepository<Deal, UUID> {

    Optional<Deal> findFirstByCustomerIdAndStageNotInOrderByUpdatedAtDesc(
            UUID customerId,
            List<DealStage> closedStages
    );

    @EntityGraph(attributePaths = "customer")
    List<Deal> findAllByOrderByUpdatedAtDesc();

    @Query("""
            SELECT d FROM Deal d
            WHERE d.replied = false
              AND d.stage IN (
                  com.microCrm.backend.domain.enums.DealStage.NEW_INQUIRY,
                  com.microCrm.backend.domain.enums.DealStage.QUOTED
              )
              AND d.windowExpiresAt IS NOT NULL
              AND d.windowExpiresAt > :now
              AND d.windowExpiresAt <= :threshold
            """)
    List<Deal> findDealsWithExpiringWindow(
            @Param("now") LocalDateTime now,
            @Param("threshold") LocalDateTime threshold
    );
}
