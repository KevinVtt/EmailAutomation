package com.emailfilter.service;

import com.emailfilter.model.User;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Avisos de aprobación/rechazo de acceso.
 *
 * Render Free bloquea los puertos SMTP salientes (25, 465, 587), así que en producción el
 * correo sale por la API HTTP de Brevo (BREVO_API_KEY, puerto 443). SMTP (MAIL_HOST) queda
 * solo como alternativa para desarrollo local. Los correos del usuario (Gmail API / Graph)
 * no pasan por acá.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountMailService {

    static final String BREVO_URL = "https://api.brevo.com/v3/smtp/email";
    private static final int MAX_ATTEMPTS = 3;

    private final JavaMailSender mailSender;
    private final RestTemplate restTemplate;

    @Value("${app.mail.brevo-api-key:}")
    private String brevoApiKey;

    @Value("${app.mail.from-name:EmailFilter AI}")
    private String fromName;

    @Value("${spring.mail.host:}")
    private String host;

    @Value("${spring.mail.username:}")
    private String username;

    @Value("${app.mail.from:}")
    private String from;

    @Value("${app.mail.retry-delay-ms:2000}")
    private long retryDelayMs;

    @PostConstruct
    void checkConfig() {
        if (isBlank(brevoApiKey) && isBlank(host)) {
            log.warn("Sin BREVO_API_KEY ni MAIL_HOST: no se enviarán los avisos de aprobación/rechazo por email.");
        } else if (!isBlank(brevoApiKey) && isBlank(sender())) {
            log.warn("BREVO_API_KEY sin MAIL_FROM: Brevo rechaza correos sin remitente verificado.");
        }
    }

    /** No lanza: un proveedor de correo caído no puede tumbar la aprobación. */
    @Async
    public void sendAccessResult(User user, boolean approved) {
        try {
            var name = !isBlank(user.getName()) ? user.getName() : user.getEmail();
            var subject = approved
                    ? "Solicitud aprobada — EmailFilter AI"
                    : "Solicitud rechazada — EmailFilter AI";
            var text = approved
                    ? "Hola " + name + ":\n\nTu solicitud de acceso a EmailFilter AI fue aprobada. "
                            + "Ya puedes iniciar sesión con tu cuenta.\n"
                    : "Hola " + name + ":\n\nTu solicitud de acceso a EmailFilter AI fue rechazada.\n";

            Runnable send;
            if (!isBlank(brevoApiKey)) {
                send = () -> sendWithBrevo(user.getEmail(), name, subject, text);
            } else if (!isBlank(host)) {
                send = () -> sendWithSmtp(user.getEmail(), subject, text);
            } else {
                log.warn("Sin BREVO_API_KEY ni MAIL_HOST: no se envía el aviso de acceso a {}", user.getEmail());
                return;
            }
            sendWithRetry(send, user.getEmail(), approved);
        } catch (Exception e) {
            log.warn("No se pudo enviar el aviso de acceso a {}: {}", user.getEmail(), e.getMessage());
        }
    }

    private void sendWithRetry(Runnable send, String to, boolean approved) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                send.run();
                log.info("Aviso de acceso ({}) enviado a {}", approved ? "aprobado" : "rechazado", to);
                return;
            } catch (Exception e) {
                if (attempt == MAX_ATTEMPTS) {
                    log.warn("No se pudo enviar el aviso de acceso a {} tras {} intentos: {}",
                            to, MAX_ATTEMPTS, e.getMessage());
                    return;
                }
                log.warn("Fallo el aviso de acceso a {} (intento {}/{}): {}", to, attempt, MAX_ATTEMPTS, e.getMessage());
                try {
                    Thread.sleep(retryDelayMs);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void sendWithBrevo(String to, String toName, String subject, String text) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.set("api-key", brevoApiKey);

        var senderMap = new LinkedHashMap<String, String>();
        senderMap.put("email", sender());
        if (!isBlank(fromName)) senderMap.put("name", fromName);

        var body = new LinkedHashMap<String, Object>();
        body.put("sender", senderMap);
        body.put("to", List.of(Map.of("email", to, "name", toName)));
        body.put("subject", subject);
        body.put("textContent", text);

        // 4xx/5xx lanzan RestClientException y se reintentan en sendWithRetry.
        restTemplate.postForEntity(BREVO_URL, new HttpEntity<>(body, headers), String.class);
    }

    private void sendWithSmtp(String to, String subject, String text) {
        var message = new SimpleMailMessage();
        message.setTo(to);
        var sender = sender();
        if (!isBlank(sender)) message.setFrom(sender);
        message.setSubject(subject);
        message.setText(text);
        mailSender.send(message);
    }

    private String sender() {
        return !isBlank(from) ? from : username;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
