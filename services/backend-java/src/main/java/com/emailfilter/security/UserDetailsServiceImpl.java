package com.emailfilter.security;

import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;
import com.emailfilter.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserRepository userRepository;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        var user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
        return buildUserDetails(user);
    }

    public UserDetails loadUserById(UUID id) {
        return buildUserDetails(loadUserEntityById(id));
    }

    public User loadUserEntityById(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + id));
    }

    private UserDetails buildUserDetails(User user) {
        if ((user.getStatus() != null && user.getStatus() != UserStatus.APPROVED)
                || !Boolean.TRUE.equals(user.getActive())) {
            throw new UsernameNotFoundException("Cuenta sin acceso: " + user.getEmail());
        }
        var role = user.getRole() != null ? user.getRole() : UserRole.USER;
        var authority = new SimpleGrantedAuthority("ROLE_" + role.name());
        return new org.springframework.security.core.userdetails.User(
                user.getId().toString(),
                "",
                List.of(authority)
        );
    }
}
