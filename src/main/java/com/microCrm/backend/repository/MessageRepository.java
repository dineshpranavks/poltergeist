package com.microCrm.backend.repository;

import com.microCrm.backend.domain.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    List<Message> findTop5ByDealIdOrderByCreatedAtDesc(UUID dealId);

    List<Message> findByDealIdOrderByCreatedAtAsc(UUID dealId);

    @Modifying
    @Query(value = "UPDATE messages SET embedding = CAST(:vectorString AS vector) WHERE id = :id", nativeQuery = true)
    void updateEmbedding(@Param("id") UUID id, @Param("vectorString") String vectorString);

    @Query(value = """
            SELECT m.deal_id
            FROM messages m
            WHERE m.embedding IS NOT NULL
            GROUP BY m.deal_id
            ORDER BY MIN(m.embedding <=> CAST(:queryVector AS vector))
            LIMIT 10
            """, nativeQuery = true)
    List<UUID> findSimilarDealIds(@Param("queryVector") String queryVector);
}
