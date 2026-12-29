package main

import (
	"bytes"
	"context"
	"errors"
	"os/exec"
	"sync"
	"time"
)

const (
	diagnosisTimeout = 8 * time.Second
	maxOutputBytes   = 64 << 10
)

type diagnosisResult struct {
	Host       string `json:"host"`
	Output     string `json:"output"`
	ExitCode   int    `json:"exitCode"`
	DurationMs int64  `json:"durationMs"`
	TimedOut   bool   `json:"timedOut"`
	Truncated  bool   `json:"truncated"`
}

func runDiagnosis(ctx context.Context, host string) (diagnosisResult, error) {
	started := time.Now()

	// 故意保留的漏洞：host 未做任何 shell 元字符过滤，直接拼接进 shell 命令。
	// 正确做法见 README「修复对照」：使用参数数组调用 ping，不经过 shell。
	command := "ping -c 2 -W 1 " + host
	cmd := exec.CommandContext(ctx, "/bin/sh", "-c", command)
	configureCommand(cmd)
	cmd.WaitDelay = 2 * time.Second

	output := &limitedBuffer{limit: maxOutputBytes}
	cmd.Stdout = output
	cmd.Stderr = output

	runErr := cmd.Run()
	result := diagnosisResult{
		Host:       host,
		Output:     output.String(),
		DurationMs: time.Since(started).Milliseconds(),
		Truncated:  output.Truncated(),
	}
	if result.Truncated {
		result.Output += "\n…（输出过长，已截断）"
	}

	if runErr == nil {
		return result, nil
	}
	var exitErr *exec.ExitError
	if errors.As(runErr, &exitErr) {
		result.ExitCode = exitErr.ExitCode()
		result.TimedOut = errors.Is(ctx.Err(), context.DeadlineExceeded)
		return result, nil
	}
	if ctxErr := ctx.Err(); ctxErr != nil {
		result.ExitCode = -1
		result.TimedOut = errors.Is(ctxErr, context.DeadlineExceeded)
		return result, nil
	}
	return result, runErr
}

// limitedBuffer 限制诊断输出为 64 KiB，避免恶意命令无限输出耗尽 128MB 容器内存。
type limitedBuffer struct {
	mu        sync.Mutex
	buf       bytes.Buffer
	limit     int
	truncated bool
}

func (b *limitedBuffer) Write(p []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if len(p) == 0 {
		return 0, nil
	}
	remaining := b.limit - b.buf.Len()
	if remaining <= 0 {
		b.truncated = true
		return len(p), nil
	}
	if len(p) > remaining {
		_, _ = b.buf.Write(p[:remaining])
		b.truncated = true
		return len(p), nil
	}
	_, _ = b.buf.Write(p)
	return len(p), nil
}

func (b *limitedBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.String()
}

func (b *limitedBuffer) Truncated() bool {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.truncated
}
