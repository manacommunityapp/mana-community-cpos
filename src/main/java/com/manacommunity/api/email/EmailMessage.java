package com.manacommunity.api.email;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class EmailMessage {
    private String to;
    private String toName;
    private String subject;
    private String htmlBody;
    private String textBody;
}
