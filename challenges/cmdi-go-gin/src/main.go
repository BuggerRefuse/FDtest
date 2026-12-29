// CNS-A 靶场场景 5：命令注入（Go · Gin）
//
// 这是一个故意存在命令注入漏洞的教学应用，禁止部署到公网。
// 应用进程只监听容器内 8080，由非 root 用户运行。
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
	"unicode/utf8"

	"github.com/gin-gonic/gin"
)

//go:embed web/index.html web/static/style.css web/static/app.js
var webFiles embed.FS

const (
	listenAddress = ":8080"
	maxHostRunes  = 512
	maxJSONBytes  = 16 << 10
)

func main() {
	// 供 Docker healthcheck 调用的轻量探测模式，不启动 HTTP 服务。
	if len(os.Args) > 1 && os.Args[1] == "healthcheck" {
		os.Exit(probeHealth())
	}

	gin.SetMode(gin.ReleaseMode)
	router := newRouter(strings.TrimSpace(os.Getenv("FLAG")))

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
		log.Printf("NetOps connectivity diagnostics listening on %s (release mode)", listenAddress)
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

func newRouter(expectedFlag string) *gin.Engine {
	gin.SetMode(gin.ReleaseMode)
	router := gin.New()
	// 不信任任何代理转发头；本应用不依赖客户端 IP。
	_ = router.SetTrustedProxies(nil)
	router.Use(
		gin.LoggerWithConfig(gin.LoggerConfig{SkipPaths: []string{"/healthz"}}),
		gin.Recovery(),
		securityHeaders(),
	)

	router.GET("/", serveAsset("web/index.html", "text/html; charset=utf-8"))
	router.GET("/static/style.css", serveAsset("web/static/style.css", "text/css; charset=utf-8"))
	router.GET("/static/app.js", serveAsset("web/static/app.js", "text/javascript; charset=utf-8"))

	router.GET("/healthz", handleHealth)
	router.POST("/api/diagnose", handleDiagnose)
	router.POST("/verify", handleVerify(expectedFlag))

	return router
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
		"service": "netops-diagnostics",
	})
}

func handleDiagnose(c *gin.Context) {
	c.Request.Body = http.MaxBytesReader(c.Writer, c.Request.Body, maxJSONBytes)
	var request struct {
		Host string `json:"host"`
	}
	if err := json.NewDecoder(c.Request.Body).Decode(&request); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"error": "请求格式不正确，请输入 JSON 请求体。"})
		return
	}

	host := strings.TrimSpace(request.Host)
	if host == "" {
		c.JSON(http.StatusBadRequest, gin.H{"error": "请输入目标主机或 IP 地址。"})
		return
	}
	if utf8.RuneCountInString(host) > maxHostRunes {
		c.JSON(http.StatusBadRequest, gin.H{"error": "目标地址过长，最多支持 512 个字符。"})
		return
	}

	ctx, cancel := context.WithTimeout(c.Request.Context(), diagnosisTimeout)
	defer cancel()

	result, err := runDiagnosis(ctx, host)
	if err != nil {
		log.Printf("diagnosis command could not be started: %v", err)
		c.JSON(http.StatusInternalServerError, gin.H{"error": "诊断服务暂时不可用，请稍后重试。"})
		return
	}

	c.Header("Cache-Control", "no-store")
	c.JSON(http.StatusOK, result)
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
