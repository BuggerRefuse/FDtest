package com.fdtest.platform.user;

import com.fdtest.platform.audit.Audit;
import com.fdtest.platform.common.ApiResponse;
import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.common.PageResult;
import com.fdtest.platform.user.dto.AdminUserUpdateRequest;
import com.fdtest.platform.user.dto.ResetPasswordRequest;
import com.fdtest.platform.user.dto.UserView;
import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminUserController(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping
    public ApiResponse<PageResult<UserView>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.ASC, "id"));
        Specification<User> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (keyword != null && !keyword.isBlank()) {
                String pattern = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("username")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("nickname"), "")), pattern)));
            }
            if (role != null && !role.isBlank()) {
                predicates.add(cb.equal(root.get("role"), role.trim().toUpperCase(Locale.ROOT)));
            }
            if (enabled != null) {
                predicates.add(cb.equal(root.get("enabled"), enabled));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<User> result = userRepository.findAll(spec, pageable);
        List<UserView> items = result.getContent().stream().map(UserView::from).toList();
        return ApiResponse.ok(new PageResult<>(items, result.getTotalElements(), safePage, safeSize));
    }

    @Audit(action = "ADMIN_UPDATE_USER", resource = "user")
    @PatchMapping("/{id}")
    public ApiResponse<UserView> update(@PathVariable Long id,
                                        @Valid @RequestBody AdminUserUpdateRequest request,
                                        Authentication authentication) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "user not found"));
        Long currentUserId = (Long) authentication.getDetails();
        String newRole = request.role() == null ? null : request.role().trim().toUpperCase(Locale.ROOT);
        boolean roleChanged = newRole != null && !newRole.equals(user.getRole());
        boolean disabling = Boolean.FALSE.equals(request.enabled()) && user.isEnabled();
        if (Objects.equals(currentUserId, id) && (roleChanged || disabling)) {
            throw new BusinessException(409, "cannot change own admin access");
        }
        if (roleChanged && "USER".equals(newRole) && "ADMIN".equals(user.getRole())
                && userRepository.countByRole("ADMIN") <= 1) {
            throw new BusinessException(409, "cannot remove last admin");
        }
        if (disabling && "ADMIN".equals(user.getRole()) && userRepository.countByRole("ADMIN") <= 1) {
            throw new BusinessException(409, "cannot disable last admin");
        }
        if (newRole != null) {
            user.setRole(newRole);
        }
        if (request.enabled() != null) {
            user.setEnabled(request.enabled());
        }
        if (request.nickname() != null) {
            user.setNickname(request.nickname().trim());
        }
        return ApiResponse.ok(UserView.from(userRepository.save(user)));
    }

    @Audit(action = "ADMIN_RESET_PASSWORD", resource = "user")
    @PostMapping("/{id}/reset-password")
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
                                           @Valid @RequestBody ResetPasswordRequest request) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "user not found"));
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        return ApiResponse.ok();
    }
}