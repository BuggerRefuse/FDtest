package main

import (
	"net/http"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/gin-gonic/gin"
)

const maxUsernameRunes = 64

func normalizeUsername(raw string) string {
	return strings.ToLower(strings.TrimSpace(raw))
}

func currentSessionID(c *gin.Context) string {
	cookie, err := c.Request.Cookie(sessionCookieName)
	if err != nil {
		return ""
	}
	return cookie.Value
}

func setSessionCookie(c *gin.Context, sessionID string) {
	http.SetCookie(c.Writer, &http.Cookie{
		Name:     sessionCookieName,
		Value:    sessionID,
		Path:     "/",
		MaxAge:   int(sessionTTL / time.Second),
		HttpOnly: true,
		SameSite: http.SameSiteLaxMode,
	})
}

func clearSessionCookie(c *gin.Context) {
	http.SetCookie(c.Writer, &http.Cookie{
		Name:     sessionCookieName,
		Value:    "",
		Path:     "/",
		MaxAge:   -1,
		HttpOnly: true,
		SameSite: http.SameSiteLaxMode,
	})
}

func handleLogin(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, maxJSONBytes)
		var req struct {
			Username string `json:"username"`
			Password string `json:"password"`
		}
		if err := c.ShouldBindJSON(&req); err != nil {
			c.JSON(http.StatusBadRequest, gin.H{"error": "请求格式不正确。"})
			return
		}
		username := normalizeUsername(req.Username)
		if username == "" || req.Password == "" || utf8.RuneCountInString(username) > maxUsernameRunes {
			c.JSON(http.StatusBadRequest, gin.H{"error": "请输入用户名和密码。"})
			return
		}
		if _, ok := st.authenticate(username, req.Password); !ok {
			c.Header("Cache-Control", "no-store")
			c.JSON(http.StatusUnauthorized, gin.H{"error": "用户名或密码不正确。"})
			return
		}
		sessionID, err := st.createSession(username)
		if err != nil {
			c.JSON(http.StatusInternalServerError, gin.H{"error": "登录失败，请稍后重试。"})
			return
		}
		setSessionCookie(c, sessionID)
		c.Header("Cache-Control", "no-store")
		c.JSON(http.StatusOK, gin.H{"message": "登录成功。"})
	}
}

func handleLogout(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		if id := currentSessionID(c); id != "" {
			st.destroySession(id)
		}
		clearSessionCookie(c)
		c.Header("Cache-Control", "no-store")
		c.JSON(http.StatusOK, gin.H{"message": "已退出登录。"})
	}
}

func handleMe(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		user, ok := st.sessionUser(currentSessionID(c))
		if !ok {
			c.JSON(http.StatusUnauthorized, gin.H{"error": "未登录或会话已过期。"})
			return
		}
		c.JSON(http.StatusOK, gin.H{"user": user})
	}
}

func handleMailbox(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		user, ok := st.sessionUser(currentSessionID(c))
		if !ok {
			c.JSON(http.StatusUnauthorized, gin.H{"error": "未登录或会话已过期。"})
			return
		}
		c.JSON(http.StatusOK, gin.H{"messages": st.mailboxOf(user.Username)})
	}
}

// handleForgot 处理“忘记密码”：无论账号是否存在都返回同一条提示，避免账号枚举。
// 令牌只会投递到账号本人的站内信箱。
func handleForgot(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, maxJSONBytes)
		var req struct {
			Username string `json:"username"`
		}
		if err := c.ShouldBindJSON(&req); err != nil {
			c.JSON(http.StatusBadRequest, gin.H{"error": "请求格式不正确。"})
			return
		}
		username := normalizeUsername(req.Username)
		if username == "" || utf8.RuneCountInString(username) > maxUsernameRunes {
			c.JSON(http.StatusBadRequest, gin.H{"error": "请输入要找回的账号名。"})
			return
		}
		if st.userExists(username) {
			st.issueReset(username)
		}
		c.JSON(http.StatusOK, gin.H{
			"message": "如果该账号存在，重置令牌已发送至该账号的站内信箱，10 分钟内有效。",
		})
	}
}

func handleReset(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, maxJSONBytes)
		var req struct {
			Username    string `json:"username"`
			Token       string `json:"token"`
			NewPassword string `json:"newPassword"`
		}
		if err := c.ShouldBindJSON(&req); err != nil {
			c.JSON(http.StatusBadRequest, gin.H{"error": "请求格式不正确。"})
			return
		}
		username := normalizeUsername(req.Username)
		token := strings.TrimSpace(req.Token)
		if username == "" || token == "" || req.NewPassword == "" {
			c.JSON(http.StatusBadRequest, gin.H{"error": "请填写账号、重置令牌和新密码。"})
			return
		}
		switch st.resetPassword(username, token, req.NewPassword) {
		case outcomeOK:
			clearSessionCookie(c)
			c.JSON(http.StatusOK, gin.H{"message": "密码已重置，请使用新密码登录。"})
		case outcomeLocked:
			c.JSON(http.StatusTooManyRequests, gin.H{"error": "该账号的重置尝试次数过多，已临时锁定，请 10 分钟后再试。"})
		case outcomeWeakPassword:
			c.JSON(http.StatusBadRequest, gin.H{"error": "新密码长度需为 8 到 64 个字符。"})
		default:
			c.JSON(http.StatusBadRequest, gin.H{"error": "重置令牌无效或已过期。"})
		}
	}
}

// handleAdminFlag 仅管理员角色可访问；普通用户返回 403。
func handleAdminFlag(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		user, ok := st.sessionUser(currentSessionID(c))
		if !ok {
			c.JSON(http.StatusUnauthorized, gin.H{"error": "未登录或会话已过期。"})
			return
		}
		if user.Role != "admin" {
			c.JSON(http.StatusForbidden, gin.H{"error": "仅管理员可访问管理控制台。"})
			return
		}
		c.JSON(http.StatusOK, gin.H{"flag": st.flag})
	}
}