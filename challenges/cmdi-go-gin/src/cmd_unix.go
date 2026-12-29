//go:build unix

package main

import (
	"os/exec"
	"syscall"
)

// configureCommand 让 shell 在独立进程组中运行；超时时终止整个诊断命令树，
// 而不是只杀掉外层 shell。
func configureCommand(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	cmd.Cancel = func() error {
		if cmd.Process == nil {
			return nil
		}
		return syscall.Kill(-cmd.Process.Pid, syscall.SIGKILL)
	}
}
