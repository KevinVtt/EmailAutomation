package com.emailfilter.service;

import com.emailfilter.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountMailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    @Mock
    private RestTemplate restTemplate;

    private AccountMailService service;

    @BeforeEach
    void setUp() {
        service = new AccountMailService(mailSender, restTemplate);
        ReflectionTestUtils.setField(service, "brevoApiKey", "");
        ReflectionTestUtils.setField(service, "fromName", "EmailFilter AI");
        ReflectionTestUtils.setField(service, "host", "");
        ReflectionTestUtils.setField(service, "username", "");
        ReflectionTestUtils.setField(service, "from", "");
        ReflectionTestUtils.setField(service, "retryDelayMs", 0L);
    }

    private User user() {
        return User.builder().email("a@example.com").name("Ana").build();
    }

    @Test
    void withoutBrevoNorHost_doesNotSend() {
        service.sendAccessResult(user(), true);

        verifyNoInteractions(mailSender, restTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void withBrevo_sendsOverHttpAndNotSmtp() {
        ReflectionTestUtils.setField(service, "brevoApiKey", "xkeysib-test");
        ReflectionTestUtils.setField(service, "from", "noreply@example.com");
        ReflectionTestUtils.setField(service, "host", "smtp.test");
        when(restTemplate.postForEntity(eq(AccountMailService.BREVO_URL), any(), eq(String.class)))
                .thenReturn(ResponseEntity.status(201).body("{\"messageId\":\"x\"}"));

        service.sendAccessResult(user(), true);

        var captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForEntity(eq(AccountMailService.BREVO_URL), captor.capture(), eq(String.class));
        verifyNoInteractions(mailSender);
        var entity = captor.getValue();
        assertEquals("xkeysib-test", entity.getHeaders().getFirst("api-key"));
        var body = (Map<String, Object>) entity.getBody();
        assertEquals("noreply@example.com", ((Map<String, String>) body.get("sender")).get("email"));
        assertEquals("a@example.com", ((List<Map<String, String>>) body.get("to")).get(0).get("email"));
        assertTrue(body.get("subject").toString().contains("aprobada"));
        assertTrue(body.get("textContent").toString().contains("Ana"));
    }

    @Test
    void brevoTransientFailure_retriesAndSends() {
        ReflectionTestUtils.setField(service, "brevoApiKey", "xkeysib-test");
        ReflectionTestUtils.setField(service, "from", "noreply@example.com");
        when(restTemplate.postForEntity(eq(AccountMailService.BREVO_URL), any(), eq(String.class)))
                .thenThrow(new ResourceAccessException("timeout"))
                .thenReturn(ResponseEntity.status(201).build());

        service.sendAccessResult(user(), false);

        verify(restTemplate, times(2)).postForEntity(eq(AccountMailService.BREVO_URL), any(), eq(String.class));
    }

    @Test
    void brevoFailure_isSwallowed() {
        ReflectionTestUtils.setField(service, "brevoApiKey", "xkeysib-test");
        when(restTemplate.postForEntity(eq(AccountMailService.BREVO_URL), any(), eq(String.class)))
                .thenThrow(new ResourceAccessException("caído"));

        assertDoesNotThrow(() -> service.sendAccessResult(user(), true));
        verify(restTemplate, times(3)).postForEntity(eq(AccountMailService.BREVO_URL), any(), eq(String.class));
    }

    @Test
    void withHostOnly_sendsApprovedMessageBySmtp() {
        ReflectionTestUtils.setField(service, "host", "smtp.test");
        ReflectionTestUtils.setField(service, "from", "noreply@example.com");

        service.sendAccessResult(user(), true);

        var captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        verifyNoInteractions(restTemplate);
        var message = captor.getValue();
        assertEquals("a@example.com", message.getTo()[0]);
        assertEquals("noreply@example.com", message.getFrom());
        assertTrue(message.getSubject().contains("aprobada"));
    }

    @Test
    void smtpFailure_isSwallowed() {
        ReflectionTestUtils.setField(service, "host", "smtp.test");
        doThrow(new RuntimeException("caído")).when(mailSender).send(any(SimpleMailMessage.class));

        assertDoesNotThrow(() -> service.sendAccessResult(user(), false));
        verify(mailSender, times(3)).send(any(SimpleMailMessage.class));
    }
}
