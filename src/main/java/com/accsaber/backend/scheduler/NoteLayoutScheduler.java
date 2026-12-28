package com.accsaber.backend.scheduler;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.accsaber.backend.service.map.NoteDifficultyService;
import com.accsaber.backend.service.map.NoteLayoutService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class NoteLayoutScheduler {

    private final NoteLayoutService noteLayoutService;
    private final NoteDifficultyService noteDifficultyService;

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void buildMissing() {
        noteLayoutService.buildMissing();
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 180_000)
    public void rateMissing() {
        noteDifficultyService.rateMissing();
    }
}
