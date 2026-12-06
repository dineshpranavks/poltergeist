package com.microCrm.backend.worker;

import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.repository.DealRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class WindowMonitorJob {

    private static final Logger log = LoggerFactory.getLogger(WindowMonitorJob.class);

    private final DealRepository dealRepository;

    public WindowMonitorJob(DealRepository dealRepository) {
        this.dealRepository = dealRepository;
    }

    @Scheduled(fixedRate = 900000)
    @Transactional
    public void checkExpiringWindows() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime threshold = now.plusHours(4);
        List<Deal> expiringDeals = dealRepository.findDealsWithExpiringWindow(now, threshold);

        for (Deal deal : expiringDeals) {
            log.warn("SLA Warning: Deal '{}' (id={}) for customer {} expires at {}",
                    deal.getTitle(),
                    deal.getId(),
                    deal.getCustomer().getPhoneNumber(),
                    deal.getWindowExpiresAt());

            if (deal.getSuggestedReply() == null || deal.getSuggestedReply().isBlank()) {
                String name = deal.getCustomer().getDisplayName();
                String displayName = (name != null && !name.isBlank()) ? name : deal.getCustomer().getPhoneNumber();
                deal.setSuggestedReply(
                        "Hi " + displayName + ", just checking in on your inquiry\u2014let us know if you have any questions!"
                );
                dealRepository.save(deal);
            }
        }
    }
}
