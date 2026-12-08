package com.emailfilter.service;

import com.emailfilter.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountMailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    private AccountMailService service;

    @BeforeEach
    void setUp() {
        service = new AccountMailService(mailSender);
        ReflectionTestUtils.setField(service, "host", "");
        ReflectionTestUtils.setField(service, "username", "");
        ReflectionTestUtils.setField(service, "from", "");
        ReflectionTestUtils.setField(service, "retryDelayMs", 0L);
    }

    private User user() {
        return User.builder().email("a@example.com").name("Ana").build();
    }

    @Test
    void withoutHost_doesNotSend() {
        service.sendAccessResult(user(), true);

        verifyNoInteractions(mailSender);
    }

    @Test
    void withHost_sendsApprovedMessage() {
        ReflectionTestUtils.setField(service, "host", "smtp.test");
        ReflectionTestUtils.setField(service, "from", "noreply@example.com");

        service.sendAccessResult(user(), true);

        var captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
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

    @Test
    void smtpTransientFailure_retriesAndSends() {
        ReflectionTestUtils.setField(service, "host", "smtp.test");
        doThrow(new RuntimeException("caído"))
                .doNothing()
                .when(mailSender).send(any(SimpleMailMessage.class));

        service.sendAccessResult(user(), true);

        verify(mailSender, times(2)).send(any(SimpleMailMessage.class));
    }
}
