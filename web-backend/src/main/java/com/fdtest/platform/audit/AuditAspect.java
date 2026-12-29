package com.fdtest.platform.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
public class AuditAspect {

    private final AuditService auditService;

    public AuditAspect(AuditService auditService) {
        this.auditService = auditService;
    }

    @Around("@annotation(audit)")
    public Object around(ProceedingJoinPoint joinPoint, Audit audit) throws Throwable {
        long start = System.currentTimeMillis();
        boolean success = true;
        String detail = null;
        try {
            return joinPoint.proceed();
        } catch (Throwable ex) {
            success = false;
            detail = ex.getMessage();
            throw ex;
        } finally {
            AuditLog entry = new AuditLog();
            entry.setAction(audit.action());
            entry.setResource(audit.resource());
            entry.setSuccess(success);
            entry.setDetail(detail);
            entry.setCostMs(System.currentTimeMillis() - start);
            entry.setStatus(success ? 200 : 500);
            fillRequest(entry);
            auditService.record(entry);
        }
    }

    private void fillRequest(AuditLog entry) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getDetails() instanceof Long userId) {
            entry.setUserId(userId);
            entry.setUsername(authentication.getName());
        } else {
            entry.setUsername("anonymous");
        }

        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            HttpServletRequest request = servletAttributes.getRequest();
            entry.setMethod(request.getMethod());
            entry.setPath(request.getRequestURI());
            String forwarded = request.getHeader("X-Forwarded-For");
            entry.setIp(forwarded != null && !forwarded.isBlank()
                    ? forwarded.split(",")[0].trim()
                    : request.getRemoteAddr());
        }
    }
}
