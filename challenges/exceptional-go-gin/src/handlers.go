package main

import (
	"net/http"
	"strconv"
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

type publicUser struct {
	ID          int    `json:"id"`
	Username    string `json:"username"`
	DisplayName string `json:"displayName"`
	Role        string `json:"role"`
}

func toPublicUser(u *userRecord) publicUser {
	return publicUser{ID: u.ID, Username: u.Username, DisplayName: u.DisplayName, Role: u.Role}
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
		setSessionCookie(c, st.createSession(username))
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
		c.JSON(http.StatusOK, gin.H{"user": toPublicUser(user)})
	}
}

func handleTaskList(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		user, ok := st.sessionUser(currentSessionID(c))
		if !ok {
			c.JSON(http.StatusUnauthorized, gin.H{"error": "未登录或会话已过期。"})
			return
		}
		c.JSON(http.StatusOK, gin.H{"tasks": st.listTasksFor(user.ID)})
	}
}

// handleTaskDetail 返回任务详情（GET /api/tasks/:id）。
//
// ⚠ 故意保留的漏洞（A10:2025 / CWE-636 未安全失败、“失败开放”）：
//
//	路径参数 ./:id 用 strconv.Atoi 解析为任务编号。正常路径会校验任务归属（只有任务
//	归属人才能查看，系统初始化任务 id=0 归属 system，普通用户访问 /api/tasks/0 会得到 403）。
//	但当 :id 不是合法整数时（如 not-a-number、1.5、99999999999999999999），本函数没有
//	立即返回 400，而是“容错”回退到系统初始化任务（id=0）并直接返回——这条异常分支跳过
//	了归属校验，导致普通用户读到 id=0 系统任务 result 中的实例 Flag。
//	正确做法见 README「修复对照」：解析失败立即返回 400，任何异常分支都 deny-by-default。
func handleTaskDetail(st *store) gin.HandlerFunc {
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		user, ok := st.sessionUser(currentSessionID(c))
		if !ok {
			c.JSON(http.StatusUnauthorized, gin.H{"error": "未登录或会话已过期。"})
			return
		}

		id, err := strconv.Atoi(c.Param("id"))
		if err != nil {
			// ⚠ 失败开放：解析失败没有返回 400，而是回退到系统初始化任务并跳过了归属校验。
			task := st.systemTask()
			c.JSON(http.StatusOK, gin.H{"task": task})
			return
		}

		task, found := st.taskByID(id)
		if !found {
			c.JSON(http.StatusNotFound, gin.H{"error": "任务不存在。"})
			return
		}
		// 正常路径：只允许任务归属人查看本人任务（id=0 的系统任务归属 system，普通用户 403）。
		if task.OwnerID != user.ID {
			c.JSON(http.StatusForbidden, gin.H{"error": "无权查看该任务。"})
			return
		}
		c.JSON(http.StatusOK, gin.H{"task": task})
	}
}