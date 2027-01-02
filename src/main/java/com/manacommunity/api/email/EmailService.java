package com.manacommunity.api.email;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class EmailService {
    public void send(EmailMessage message) {
        if (message != null) {
            log.info("[CPOS-Email] Queued email to={} subject={}", message.getTo(), message.getSubject());
        }
    }
}
