package main

import (
	"fmt"
	"math/rand"
	"time"
)

// resetTokenDigits 是重置令牌的位数（6 位十进制数字，空间 10^6）。
const resetTokenDigits = 6

// issueResetToken 生成密码重置令牌。
//
// ⚠ 故意保留的漏洞（A04:2025 / CWE-338：使用密码学弱伪随机数生成器）：
//
//	令牌使用 math/rand 生成，并以「当前秒级 Unix 时间戳」作为种子；因为每次申请都
//	用当时的秒重新播种，对任意一秒 s，令牌 F(s) 都是完全确定、可离线复现的。
//	攻击者拿到自己账号的令牌后，只需枚举请求时刻前后几十秒的种子即可校准出
//	服务器时钟与 F；随后对管理员发起重置申请，按同一秒算出管理员令牌。
//
// 正确做法见 README「修复对照」：crypto/rand 生成 >= 128-bit 令牌，数据库只存哈希，
// 短有效期 + 一次性 + 按账号限频，并配合失败审计与告警。
func issueResetToken() string {
	seed := time.Now().Unix()
	r := rand.New(rand.NewSource(seed))
	return fmt.Sprintf("%0*d", resetTokenDigits, r.Intn(1000000))
}