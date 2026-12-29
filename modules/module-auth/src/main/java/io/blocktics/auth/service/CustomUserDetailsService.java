package io.blocktics.auth.service;

import io.blocktics.auth.repository.UserRepository;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;
    private final LoginAttemptService loginAttemptService;
    private final UserAccessLoader userAccessLoader;

    public CustomUserDetailsService(UserRepository userRepository, LoginAttemptService loginAttemptService,
                                    UserAccessLoader userAccessLoader) {
        this.userRepository = userRepository;
        this.loginAttemptService = loginAttemptService;
        this.userAccessLoader = userAccessLoader;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // RULE-AUTH-002: rechazar antes de comprobar la contraseña si la cuenta está bloqueada
        if (username != null && loginAttemptService.isAccountLocked(username.trim())) {
            throw new LockedException("Cuenta bloqueada temporalmente por intentos fallidos");
        }
        return userRepository.findByUsername(username)
            .or(() -> userRepository.findByEmail(username))
            .map(userAccessLoader::load)
            .orElseThrow(() -> new UsernameNotFoundException("Usuario no encontrado"));
    }
}
