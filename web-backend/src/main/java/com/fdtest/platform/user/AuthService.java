package com.fdtest.platform.user;

import com.fdtest.platform.audit.AuditLog;
import com.fdtest.platform.audit.AuditService;
import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.security.JwtService;
import com.fdtest.platform.user.dto.AuthResponse;
import com.fdtest.platform.user.dto.ChangePasswordRequest;
import com.fdtest.platform.user.dto.LoginRequest;
import com.fdtest.platform.user.dto.RegisterRequest;
import com.fdtest.platform.user.dto.UserView;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditService auditService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtService jwtService, AuditService auditService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditService = auditService;
    }

    public UserView register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new BusinessException(409, "username already exists");
        }
        User user = new User();
        user.setUsername(request.username());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setNickname(request.nickname() == null || request.nickname().isBlank()
                ? request.username() : request.nickname().trim());
        user.setRole("USER");
        userRepository.save(user);
        recordLoginAudit("REGISTER", user.getUsername(), user.getId(), true, "register");
        return UserView.from(user);
    }

    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByUsername(request.username()).orElse(null);
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            recordLoginAudit("LOGIN", request.username(), user == null ? null : user.getId(),
                    false, "bad credentials");
            throw new BusinessException(401, "invalid username or password");
        }
        if (!user.isEnabled()) {
            recordLoginAudit("LOGIN", user.getUsername(), user.getId(), false, "account disabled");
            throw new BusinessException(403, "account disabled");
        }
        String token = jwtService.generateToken(user);
        recordLoginAudit("LOGIN", user.getUsername(), user.getId(), true, null);
        return new AuthResponse(token, "Bearer", jwtService.getExpiresInSeconds(), UserView.from(user));
    }

    public UserView currentUser(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new BusinessException(404, "user not found"));
        return UserView.from(user);
    }

    public void changePassword(String username, ChangePasswordRequest request) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new BusinessException(404, "user not found"));
        if (!passwordEncoder.matches(request.oldPassword(), user.getPassword())) {
            throw new BusinessException(400, "old password is incorrect");
        }
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
    }

    private void recordLoginAudit(String action, String username, Long userId, boolean success, String detail) {
        AuditLog entry = new AuditLog();
        entry.setAction(action);
        entry.setResource("auth");
        entry.setUsername(username);
        entry.setUserId(userId);
        entry.setSuccess(success);
        entry.setDetail(detail);
        entry.setMethod("POST");
        entry.setPath("/api/auth/" + action.toLowerCase());
        entry.setStatus(success ? 200 : 401);
        auditService.record(entry);
    }
}
