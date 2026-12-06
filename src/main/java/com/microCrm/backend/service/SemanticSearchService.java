package com.microCrm.backend.service;

import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.repository.DealRepository;
import com.microCrm.backend.repository.MessageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SemanticSearchService {

    private final AiExtractionService aiExtractionService;
    private final MessageRepository messageRepository;
    private final DealRepository dealRepository;

    public SemanticSearchService(
            AiExtractionService aiExtractionService,
            MessageRepository messageRepository,
            DealRepository dealRepository
    ) {
        this.aiExtractionService = aiExtractionService;
        this.messageRepository = messageRepository;
        this.dealRepository = dealRepository;
    }

    @Transactional(readOnly = true)
    public List<Deal> searchDealsByNaturalLanguage(String query) {
        if (query == null || query.isBlank()) {
            return dealRepository.findAllByOrderByUpdatedAtDesc();
        }

        String vectorString = aiExtractionService.generateVectorString(query);
        List<UUID> dealIds = messageRepository.findSimilarDealIds(vectorString);
        if (dealIds.isEmpty()) {
            return List.of();
        }

        Map<UUID, Deal> dealsById = dealRepository.findAllById(dealIds).stream()
                .collect(Collectors.toMap(Deal::getId, Function.identity()));

        return dealIds.stream()
                .map(dealsById::get)
                .filter(Objects::nonNull)
                .toList();
    }
}
