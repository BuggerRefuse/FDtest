// CNS-A 靶场场景 12：加密机制失效 —— 可预测的密码重置令牌（Go · Gin）
//
// 这是一个故意存在弱随机数漏洞的教学应用（Polaris 账号中心），禁止部署到公网。
// 应用进程只监听容器内 8080，由非 root 用户 uid/gid 10001 运行；
// 实例 Flag 由入口脚本写入 /flag（0600），仅管理员登录后的管理控制台可读。
package main

import (
	"context"
	"crypto/subtle"
	"embed"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"github.com/gin-gonic/gin"
)

//go:embed web/index.html web/forgot.html web/reset.html web/console.html web/static/style.css web/static/app.js
var webFiles embed.FS

const (
	listenAddress = ":8080"
	maxJSONBytes  = 16 << 10
	flagFile      = "/flag"
)

func main() {
	// 供 Docker healthcheck 调用的轻量探测模式，不启动 HTTP 服务。
	if len(os.Args) > 1 && os.Args[1] == "healthcheck" {
		os.Exit(probeHealth())
	}

	flagValue, err := readInstanceFlag(flagFile)
	if err != nil {
		log.Fatalf("instance flag unavailable: %v", err)
	}

	gin.SetMode(gin.ReleaseMode)
	router := newRouter(flagValue)

	server := &http.Server{
		Addr:              listenAddress,
		Handler:           router,
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	serveErr := make(chan error, 1)
	go func() {
		log.Printf("Polaris account center listening on %s (release mode)", listenAddress)
		serveErr <- server.ListenAndServe()
	}()

	select {
	case err := <-serveErr:
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Fatalf("http server: %v", err)
		}
	case <-ctx.Done():
		stop()
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if err := server.Shutdown(shutdownCtx); err != nil {
			log.Printf("graceful shutdown: %v", err)
		}
		if err := <-serveErr; err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Printf("http server: %v", err)
		}
	}
}

// readInstanceFlag 读取入口脚本写入的运行时 Flag；缺失或为空时拒绝启动（不回退环境变量）。
func readInstanceFlag(path string) (string, error) {
	raw, err := os.ReadFile(path)
	if err != nil {
		return "", errors.New("flag file is not readable")
	}
	value := strings.TrimSpace(string(raw))
	if value == "" {
		return "", errors.New("flag file is empty")
	}
	if len(value) > 512 {
		return "", errors.New("flag value is too long")
	}
	return value, nil
}

func newRouter(flagValue string) *gin.Engine {
	gin.SetMode(gin.ReleaseMode)
	st := newStore(flagValue)

	router := gin.New()
	// 不信任任何代理转发头；本应用不依赖客户端 IP。
	_ = router.SetTrustedProxies(nil)
	router.Use(
		gin.LoggerWithConfig(gin.LoggerConfig{SkipPaths: []string{"/healthz"}}),
		gin.Recovery(),
		securityHeaders(),
	)

	router.GET("/", serveAsset("web/index.html", "text/html; charset=utf-8"))
	router.GET("/forgot", serveAsset("web/forgot.html", "text/html; charset=utf-8"))
	router.GET("/reset", serveAsset("web/reset.html", "text/html; charset=utf-8"))
	router.GET("/console", requireSessionPage(st))
	router.GET("/static/style.css", serveAsset("web/static/style.css", "text/css; charset=utf-8"))
	router.GET("/static/app.js", serveAsset("web/static/app.js", "text/javascript; charset=utf-8"))

	router.GET("/healthz", handleHealth)
	router.POST("/api/login", handleLogin(st))
	router.POST("/api/logout", handleLogout(st))
	router.GET("/api/me", handleMe(st))
	router.GET("/api/mailbox", handleMailbox(st))
	router.POST("/api/password/forgot", handleForgot(st))
	router.POST("/api/password/reset", handleReset(st))
	router.GET("/api/admin/flag", handleAdminFlag(st))

	router.POST("/verify", handleVerify(flagValue))

	return router
}

// requireSessionPage 未登录访问 /console 时跳转回登录页（页面级守卫，数据仍由 API 校验会话）。
func requireSessionPage(st *store) gin.HandlerFunc {
	console, _ := webFiles.ReadFile("web/console.html")
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		if _, ok := st.sessionUser(currentSessionID(c)); !ok {
			c.Redirect(http.StatusFound, "/")
			return
		}
		c.Data(http.StatusOK, "text/html; charset=utf-8", console)
	}
}

func serveAsset(name, contentType string) gin.HandlerFunc {
	return func(c *gin.Context) {
		data, err := webFiles.ReadFile(name)
		if err != nil {
			c.Status(http.StatusInternalServerError)
			return
		}
		c.Header("Cache-Control", "no-cache")
		c.Data(http.StatusOK, contentType, data)
	}
}

func securityHeaders() gin.HandlerFunc {
	return func(c *gin.Context) {
		header := c.Writer.Header()
		header.Set("X-Content-Type-Options", "nosniff")
		header.Set("X-Frame-Options", "DENY")
		header.Set("Referrer-Policy", "no-referrer")
		header.Set(
			"Content-Security-Policy",
			"default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'",
		)
		c.Next()
	}
}

func handleHealth(c *gin.Context) {
	c.Header("Cache-Control", "no-store")
	c.JSON(http.StatusOK, gin.H{
		"status":  "UP",
		"service": "polaris-account",
	})
}

func handleVerify(expectedFlag string) gin.HandlerFunc {
	expected := []byte(strings.TrimSpace(expectedFlag))
	return func(c *gin.Context) {
		c.Header("Cache-Control", "no-store")
		c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, maxJSONBytes)

		var request struct {
			Flag any `json:"flag"`
		}
		passed := false
		if err := json.NewDecoder(c.Request.Body).Decode(&request); err == nil {
			if candidate, ok := request.Flag.(string); ok {
				candidate = strings.TrimSpace(candidate)
				if candidate != "" && len(expected) > 0 &&
					subtle.ConstantTimeCompare([]byte(candidate), expected) == 1 {
					passed = true
				}
			}
		}
		c.JSON(http.StatusOK, gin.H{"passed": passed})
	}
}

// probeHealth 供容器 HEALTHCHECK 使用：只判断本机 /healthz 是否返回 200 + status=UP。
func probeHealth() int {
	client := &http.Client{Timeout: 3 * time.Second}
	resp, err := client.Get("http://127.0.0.1:8080/healthz")
	if err != nil {
		return 1
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 4096))
		return 1
	}
	var payload struct {
		Status string `json:"status"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4096)).Decode(&payload); err != nil {
		return 1
	}
	if payload.Status != "UP" {
		return 1
	}
	return 0
}