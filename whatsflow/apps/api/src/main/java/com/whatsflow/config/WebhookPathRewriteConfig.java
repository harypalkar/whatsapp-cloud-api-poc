package com.whatsflow.config;

import java.io.IOException;
import jakarta.servlet.ServletException;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.mapper.Mapper;
import org.apache.catalina.valves.ValveBase;
import org.apache.tomcat.util.buf.MessageBytes;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Maps Meta's historical callback path {@code /webhook/whatsapp} (and legacy
 * {@code /api/webhook}) onto Relayvo's webhook controller under context-path {@code /api}.
 */
@Configuration
public class WebhookPathRewriteConfig {

    private static final String TARGET = "/api/v1/webhooks/whatsapp";

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> webhookLegacyPathRewrite() {
        return factory -> factory.addEngineValves(new ValveBase(true) {
            @Override
            public void invoke(Request request, Response response) throws IOException, ServletException {
                String uri = request.getRequestURI();
                if (isLegacyWebhookPath(uri)) {
                    rewriteToRelayvoWebhook(request);
                }
                getNext().invoke(request, response);
            }
        });
    }

    private static boolean isLegacyWebhookPath(String uri) {
        return "/webhook/whatsapp".equals(uri)
                || "/webhook/whatsapp/".equals(uri)
                || "/api/webhook".equals(uri)
                || "/api/webhook/".equals(uri);
    }

    private static void rewriteToRelayvoWebhook(Request request) throws IOException {
        MessageBytes uri = request.getCoyoteRequest().requestURI();
        uri.recycle();
        uri.setString(TARGET);

        MessageBytes decoded = request.getCoyoteRequest().decodedURI();
        decoded.recycle();
        decoded.setString(TARGET);

        request.getMappingData().recycle();
        Mapper mapper = request.getConnector().getService().getMapper();
        mapper.map(
                request.getCoyoteRequest().serverName(),
                request.getCoyoteRequest().decodedURI(),
                null,
                request.getMappingData());
    }
}
