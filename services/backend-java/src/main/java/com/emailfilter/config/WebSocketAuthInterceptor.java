package com.emailfilter.config;

import com.emailfilter.security.JwtTokenProvider;
import com.emailfilter.security.UserDetailsServiceImpl;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsServiceImpl userDetailsService;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
            String token = resolveToken(accessor);
            if (token == null || !jwtTokenProvider.isAccessToken(token)) {
                return null; // reject the handshake (no CONNECTED frame is sent)
            }
            try {
                var details = userDetailsService.loadUserById(jwtTokenProvider.getUserIdFromToken(token));
                var auth = new UsernamePasswordAuthenticationToken(
                        details.getUsername(), null, details.getAuthorities());
                SecurityContextHolder.getContext().setAuthentication(auth);
                accessor.setUser(auth);
            } catch (UsernameNotFoundException | JwtException | IllegalArgumentException e) {
                return null; // cuenta desactivada o token inválido
            }
        }
        return message;
    }

    private String resolveToken(StompHeaderAccessor accessor) {
        var authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7);
        }
        return accessor.getFirstNativeHeader("access_token");
    }
}
