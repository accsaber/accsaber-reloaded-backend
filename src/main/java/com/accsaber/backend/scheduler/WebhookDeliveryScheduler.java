package com.accsaber.backend.scheduler;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.accsaber.backend.service.webhook.WebhookDeliveryService;
import com.accsaber.backend.service.webhook.WebhookSender;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class WebhookDeliveryScheduler {

    private final WebhookSender sender;
    private final WebhookDeliveryService deliveryService;

    @Scheduled(fixedDelayString = "${accsaber.scheduler.webhook-delivery-delay:2000}")
    public void sendDue() {
        sender.sendDue();
    }

    @Scheduled(cron = "0 45 4 * * *")
    public void purgeFinished() {
        deliveryService.purgeFinished();
    }
}
