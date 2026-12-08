package com.emailfilter.service;

import com.emailfilter.model.User;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccountMailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.host:}")
    private String host;

    @Value("${spring.mail.username:}")
    private String username;

    @Value("${app.mail.from:}")
    private String from;

    @Value("${app.mail.retry-delay-ms:2000}")
    private long retryDelayMs;

    private static final int MAX_ATTEMPTS = 3;

    @PostConstruct
    void checkConfig() {
        if (host == null || host.isBlank()) {
            log.warn("MAIL_HOST vacío: no se enviarán los avisos de aprobación/rechazo por email.");
        }
    }

    /** No lanza: un SMTP caído no puede tumbar la aprobación. */
    @Async
    public void sendAccessResult(User user, boolean approved) {
        if (host == null || host.isBlank()) {
            log.warn("MAIL_HOST vacío: no se envía el aviso de acceso a {}", user.getEmail());
            return;
        }
        try {
            var message = new SimpleMailMessage();
            message.setTo(user.getEmail());
            var sender = from != null && !from.isBlank() ? from : username;
            if (sender != null && !sender.isBlank()) {
                message.setFrom(sender);
            }
            message.setSubject(approved
                    ? "Solicitud aprobada — EmailFilter AI"
                    : "Solicitud rechazada — EmailFilter AI");
            var name = user.getName() != null && !user.getName().isBlank()
                    ? user.getName()
                    : user.getEmail();
            message.setText(approved
                    ? "Hola " + name + ":\n\nTu solicitud de acceso a EmailFilter AI fue aprobada. "
                            + "Ya puedes iniciar sesión con tu cuenta.\n"
                    : "Hola " + name + ":\n\nTu solicitud de acceso a EmailFilter AI fue rechazada.\n");
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                try {
                    mailSender.send(message);
                    log.info("Aviso de acceso ({}) enviado a {}",
                            approved ? "aprobado" : "rechazado", user.getEmail());
                    return;
                } catch (Exception e) {
                    if (attempt == MAX_ATTEMPTS) {
                        log.warn("No se pudo enviar el aviso de acceso a {} tras {} intentos: {}",
                                user.getEmail(), MAX_ATTEMPTS, e.getMessage());
                        return;
                    }
                    log.warn("Fallo el aviso de acceso a {} (intento {}/{}): {}",
                            user.getEmail(), attempt, MAX_ATTEMPTS, e.getMessage());
                    try {
                        Thread.sleep(retryDelayMs);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("No se pudo enviar el aviso de acceso a {}: {}", user.getEmail(), e.getMessage());
        }
    }
}
