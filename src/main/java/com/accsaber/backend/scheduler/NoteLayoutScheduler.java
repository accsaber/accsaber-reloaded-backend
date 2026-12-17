package com.accsaber.backend.scheduler;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.accsaber.backend.service.map.NoteLayoutService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class NoteLayoutScheduler {

    private final NoteLayoutService noteLayoutService;

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void buildMissing() {
        noteLayoutService.buildMissing();
    }
}
