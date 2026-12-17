package com.enterprise.knowledgeassistant.security;

import com.enterprise.knowledgeassistant.user.EmailAddress;
import com.enterprise.knowledgeassistant.user.LoginRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    public AuthService(AuthenticationManager authenticationManager, JwtService jwtService) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
    }

    public LoginResponse login(LoginRequest request) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            EmailAddress.normalize(request.email()), request.password()));
        } catch (AuthenticationException exception) {
            throw new InvalidCredentialsException();
        }

        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        return LoginResponse.from(jwtService.issue(
                principal.getUserId(), principal.getUsername(), principal.getRole()));
    }
}
