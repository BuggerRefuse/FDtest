//go:build !unix

package main

import "os/exec"

// 非 Unix 平台仅用于本地交叉编译检查；靶场运行环境为 Linux。
func configureCommand(cmd *exec.Cmd) {
	_ = cmd
}
