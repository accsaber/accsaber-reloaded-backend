package com.accsaber.backend.model.entity.webhook;

public enum WebhookTargetType {
    player,
    clan,
    campaign,
    map;

    public String key(Object id) {
        return name() + ":" + id;
    }
}
