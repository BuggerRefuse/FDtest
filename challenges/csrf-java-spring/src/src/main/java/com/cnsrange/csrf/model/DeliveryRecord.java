package com.cnsrange.csrf.model;

import java.time.Instant;

/**
 * 管理员浏览器触发的状态变更回执（仅由服务端在处理 /api/admin/settings/* 时记录）。
 *
 * <p>字段来自真实 HTTP 请求头或服务端会话状态，用于向自动化测试/教学分析证明：
 * 这次状态变更请求确实由已登录管理员的浏览器发起，且浏览器自动携带了会话 Cookie。
 * 不记录 Cookie 值、管理员口令或 Flag。</p>
 *
 * @param browserEngine        管理员预览所用浏览器内核标识
 * @param httpMethod           状态变更请求的方法（POST / GET）
 * @param targetPath           状态变更接口路径
 * @param sessionCookieCarried 请求是否携带 JSESSIONID Cookie（只记录布尔值）
 * @param adminSessionVerified 是否通过服务端管理员会话校验
 * @param referer              浏览器实际发送的 Referer 头（预览页来自 127.0.0.1:18081）
 * @param userAgent            浏览器实际发送的 User-Agent（CNS-AdminPreview / HtmlUnit）
 * @param changed              本次请求是否真正改变了公开状态
 * @param publicFlag           请求完成后的公开状态
 * @param at                   服务端记录时间
 */
public record DeliveryRecord(
        String browserEngine,
        String httpMethod,
        String targetPath,
        boolean sessionCookieCarried,
        boolean adminSessionVerified,
        String referer,
        String userAgent,
        boolean changed,
        boolean publicFlag,
        Instant at) {
}
