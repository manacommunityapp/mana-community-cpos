package com.manacommunity.api.notification.orchestrator;

import lombok.Builder;
import lombok.Data;

import java.util.Map;

public class NotificationDtos {
    @Data
    @Builder
    public static class WhatsAppTemplateRequest {
        private String recipientPhone;
        private String templateName;
        private Map<String, String> parameters;
    }
}
