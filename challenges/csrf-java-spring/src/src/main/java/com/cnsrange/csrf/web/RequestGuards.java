package com.cnsrange.csrf.web;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** 请求辅助判断（只读，不改写请求）。 */
public final class RequestGuards {

    private RequestGuards() {
    }

    /**
     * 是否来自容器回环地址（127.0.0.1 / ::1）。
     *
     * <p>管理员登录页与预览上下文接口仅允许回环访问；管理员机器人在应用进程内用
     * http://127.0.0.1:8080 访问，满足该条件。经宿主机发布端口进入的请求通常来自
     * Docker 网桥网关，不是回环地址，因此无法访问管理员登录入口。</p>
     */
    public static boolean isLoopback(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (remote == null || remote.isBlank()) {
            return false;
        }
        try {
            return InetAddress.getByName(remote).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /**
     * 请求是否携带 JSESSIONID Cookie（只判断是否存在，不记录值）。
     * 用于回执中证明浏览器自动携带了管理员会话 Cookie。
     */
    public static boolean carriesSessionCookie(HttpServletRequest request) {
        String cookie = request.getHeader("Cookie");
        return cookie != null && cookie.contains("JSESSIONID=");
    }
}
