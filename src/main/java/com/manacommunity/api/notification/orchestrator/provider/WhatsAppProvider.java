package com.manacommunity.api.notification.orchestrator.provider;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateRequest;
import lombok.Builder;
import lombok.Data;

public interface WhatsAppProvider {
    WhatsAppResult sendTemplateMessage(WhatsAppTemplateRequest request);

    @Data
    @Builder
    class WhatsAppResult {
        private boolean success;
        private String messageId;
    }
}
