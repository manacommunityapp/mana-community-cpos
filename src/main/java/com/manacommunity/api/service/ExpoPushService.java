package com.manacommunity.api.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

@Slf4j
@Service
public class ExpoPushService {
    public void notifyCrmLeadAssigned(Long agentUserId, String leadName, String adminName, Long leadId) {
        log.debug("[CPOS-Push] Lead {} ({}) assigned to user {} by {}", leadId, leadName, agentUserId, adminName);
    }

    public void notifyCrmStageChanged(Long agentUserId, String leadName, String newStage, Long leadId) {
        log.debug("[CPOS-Push] Lead {} ({}) stage changed to {} for user {}", leadId, leadName, newStage, agentUserId);
    }

    public void notifyCrmNewInboundLead(Long agentUserId, String leadName, String portal, Long leadId) {
        log.debug("[CPOS-Push] New inbound lead {} ({}) from {} for user {}", leadId, leadName, portal, agentUserId);
    }

    public void sendToUser(Long userId, String title, String body, Map<String, Object> data, String channel) {
        log.debug("[CPOS-Push] userId={} title={} body={}", userId, title, body);
    }
}
