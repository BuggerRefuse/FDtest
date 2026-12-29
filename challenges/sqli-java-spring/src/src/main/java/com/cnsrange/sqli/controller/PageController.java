package com.cnsrange.sqli.controller;

import com.cnsrange.sqli.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 页面路由：登录页、受保护的资产控制台。
 */
@Controller
public class PageController {

    @GetMapping("/")
    public String index() {
        return "forward:/login.html";
    }

    @GetMapping("/dashboard")
    public String dashboard(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(AuthService.SESSION_KEY) == null) {
            return "redirect:/?error=login_required";
        }
        return "forward:/dashboard.html";
    }
}
