package com.accsaber.backend.scheduler;

import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.repository.application.ApplicationSessionRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicationSessionRetentionScheduler {

    private final ApplicationSessionRepository sessionRepository;

    @Scheduled(cron = "${accsaber.scheduler.application-session-retention-cron:0 30 4 * * *}")
    @Transactional
    public void purgeExpiredSessions() {
        int expired = sessionRepository.deleteExpired(Instant.now());
        if (expired > 0) {
            log.info("Purged {} expired application sessions", expired);
        }
    }
}
