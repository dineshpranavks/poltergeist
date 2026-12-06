package com.microCrm.backend.repository;

import com.microCrm.backend.domain.entity.InboundEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InboundEventRepository extends JpaRepository<InboundEvent, UUID> {

    boolean existsByIdempotencyKey(String idempotencyKey);
}
