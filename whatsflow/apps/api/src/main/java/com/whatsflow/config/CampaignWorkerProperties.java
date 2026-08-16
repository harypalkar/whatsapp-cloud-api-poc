package com.whatsflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "whatsflow.campaign")
public class CampaignWorkerProperties {
    /**
     * When false, queued campaign/flow sends are not processed by the scheduler or launch endpoints
     * unless the client passes processNow=true. Demo/local profiles set this to false so WhatsApp
     * only sends when the operator clicks a button in Demo Control.
     */
    private boolean autoSendEnabled = true;
}
