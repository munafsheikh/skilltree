package com.munafsheikh.skilltree.service;

import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.repo.AppUserRepository;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService implements UserDetailsService {

    public static final int MIN_PASSWORD_LENGTH = 12;
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");

    private final AppUserRepository users;
    private final PasswordEncoder encoder;

    public UserService(AppUserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        return users.findByUsernameIgnoreCase(username)
                .map(SkilltreeUser::forLogin)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
    }

    @Transactional
    public AppUser create(String username, String password, AppUser.Role role) {
        String name = username == null ? "" : username.strip();
        if (!USERNAME.matcher(name).matches()) {
            throw new BadRequestException("Username must be 3-64 characters: letters, digits, '.', '_' or '-'");
        }
        checkPassword(password);
        if (users.existsByUsernameIgnoreCase(name)) {
            throw new ConflictException("That username is taken");
        }
        return users.save(new AppUser(name, encoder.encode(password), role));
    }

    @Transactional
    public void changePassword(Long userId, String current, String next) {
        AppUser user = users.findById(userId).orElseThrow(() -> new NotFoundException("User"));
        if (current == null || !encoder.matches(current, user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        checkPassword(next);
        user.setPasswordHash(encoder.encode(next));
    }

    @Transactional
    public void setEnabled(Long actingUserId, Long userId, boolean enabled) {
        if (actingUserId.equals(userId) && !enabled) {
            throw new BadRequestException("You cannot disable your own account");
        }
        users.findById(userId).orElseThrow(() -> new NotFoundException("User")).setEnabled(enabled);
    }

    @Transactional(readOnly = true)
    public List<AppUser> all() {
        return users.findAllByOrderByUsernameAsc();
    }

    @Transactional(readOnly = true)
    public long count() {
        return users.count();
    }

    @Transactional(readOnly = true)
    public AppUser require(Long id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User"));
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > 128) {
            throw new BadRequestException("Password must be " + MIN_PASSWORD_LENGTH + "-128 characters");
        }
    }
}
