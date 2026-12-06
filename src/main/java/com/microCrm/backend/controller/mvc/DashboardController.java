package com.microCrm.backend.controller.mvc;

import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.enums.DealStage;
import com.microCrm.backend.repository.DealRepository;
import com.microCrm.backend.service.SemanticSearchService;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Controller
public class DashboardController {

    private final DealRepository dealRepository;
    private final SemanticSearchService semanticSearchService;

    public DashboardController(DealRepository dealRepository, SemanticSearchService semanticSearchService) {
        this.dealRepository = dealRepository;
        this.semanticSearchService = semanticSearchService;
    }

    @GetMapping("/")
    @Transactional(readOnly = true)
    public String dashboard(Model model) {
        populateBoardModel(model);
        return "dashboard";
    }

    @GetMapping("/fragments/board")
    @Transactional(readOnly = true)
    public String boardFragment(Model model) {
        populateBoardModel(model);
        return "dashboard :: kanban-board";
    }

    @GetMapping("/search")
    @Transactional(readOnly = true)
    public String search(@RequestParam(required = false) String q, Model model) {
        List<Deal> results = (q == null || q.isBlank())
                ? List.of()
                : semanticSearchService.searchDealsByNaturalLanguage(q);
        results.forEach(deal -> Hibernate.initialize(deal.getCustomer()));
        model.addAttribute("searchResults", results);
        model.addAttribute("searchQuery", q != null ? q : "");
        return "dashboard :: search-results";
    }

    private void populateBoardModel(Model model) {
        List<Deal> allDeals = dealRepository.findAllByOrderByUpdatedAtDesc();
        allDeals.forEach(deal -> Hibernate.initialize(deal.getCustomer()));

        Map<DealStage, List<Deal>> grouped = allDeals.stream()
                .collect(Collectors.groupingBy(Deal::getStage));

        List<Deal> newInquiries = grouped.getOrDefault(DealStage.NEW_INQUIRY, List.of());
        List<Deal> quotedDeals = grouped.getOrDefault(DealStage.QUOTED, List.of());
        List<Deal> wonDeals = grouped.getOrDefault(DealStage.WON_PAID, List.of());
        List<Deal> lostDeals = grouped.getOrDefault(DealStage.LOST, List.of());

        BigDecimal totalPipeline = allDeals.stream()
                .filter(d -> d.getStage() == DealStage.QUOTED || d.getStage() == DealStage.WON_PAID)
                .map(d -> d.getAmount() != null ? d.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime fourHoursFromNow = now.plusHours(4);
        int expiringCount = dealRepository.findDealsWithExpiringWindow(now, fourHoursFromNow).size();

        model.addAttribute("newInquiries", newInquiries);
        model.addAttribute("quotedDeals", quotedDeals);
        model.addAttribute("wonDeals", wonDeals);
        model.addAttribute("lostDeals", lostDeals);
        model.addAttribute("totalPipeline", totalPipeline);
        model.addAttribute("activeInquiries", newInquiries.size() + quotedDeals.size());
        model.addAttribute("expiringCount", expiringCount);
        model.addAttribute("now", now);
        model.addAttribute("fourHoursFromNow", fourHoursFromNow);
    }
}
