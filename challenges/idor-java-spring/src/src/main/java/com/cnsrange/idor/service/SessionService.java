package com.cnsrange.idor.service;

import com.cnsrange.idor.model.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

/**
 * 基于 HttpSession 的登录态读写。会话只保存最小用户信息，Cookie 为 HttpOnly + SameSite=Lax。
 */
@Component
public class SessionService {

    public static final String SESSION_KEY = "loginUser";

    public LoginUser currentUser(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object value = session.getAttribute(SESSION_KEY);
        return value instanceof LoginUser user ? user : null;
    }

    public void signIn(HttpServletRequest request, LoginUser user) {
        HttpSession session = request.getSession(true);
        // 防会话固定：认证成功后轮换 Session ID。
        request.changeSessionId();
        session.setAttribute(SESSION_KEY, user);
    }

    public void signOut(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
