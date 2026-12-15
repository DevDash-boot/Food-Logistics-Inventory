package com.foodlogistics.subscription.portone;

import com.standardwebhooks.Webhook;
import com.standardwebhooks.exceptions.EmptyWebhookSecretException;
import com.standardwebhooks.exceptions.WebhookVerificationException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import org.springframework.http.HttpHeaders;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class PortOneWebhookVerifier {

    private final PortOneProperties properties;

    public boolean verify(String rawBody, HttpHeaders headers) {
        String secret = properties.getWebhookSecret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("포트원 웹훅 시크릿이 설정되지 않았습니다");
        }
        if (rawBody == null || rawBody.isBlank()) {
            return false;
        }

        try {
            Map<String, List<String>> webhookHeaders = new HashMap<>();
            headers.forEach((name, values) -> webhookHeaders.put(name, values));
            new Webhook(secret).verify(rawBody, webhookHeaders);
            return true;
        } catch (WebhookVerificationException e) {
            return false;
        } catch (EmptyWebhookSecretException e) {
            throw new IllegalStateException("포트원 웹훅 시크릿 설정을 확인해주세요", e);
        }
    }
}
