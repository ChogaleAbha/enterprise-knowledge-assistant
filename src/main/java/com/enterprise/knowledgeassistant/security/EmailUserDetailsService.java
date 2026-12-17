package com.enterprise.knowledgeassistant.security;

import com.enterprise.knowledgeassistant.user.EmailAddress;
import com.enterprise.knowledgeassistant.user.User;
import com.enterprise.knowledgeassistant.user.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmailUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public EmailUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmail(EmailAddress.normalize(email))
                .orElseThrow(() -> new UsernameNotFoundException("Invalid email or password"));
        return new UserPrincipal(user);
    }
}
