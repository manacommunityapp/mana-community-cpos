package com.manacommunity.api.notification.provider;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SmsProvider {
    public void send(SmsSendRequest request) {
        if (request != null) {
            log.info("[CPOS-SMS] Queued SMS to={}", request.getTo());
        }
    }
}
