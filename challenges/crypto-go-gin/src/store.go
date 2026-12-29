package main

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/hex"
	"fmt"
	"sync"
	"time"

	"golang.org/x/crypto/bcrypt"
)

const (
	sessionCookieName = "polaris_session"

	sessionTTL           = 30 * time.Minute
	resetTokenTTL        = 10 * time.Minute
	maxResetFailures     = 5
	resetFailureWindow   = 10 * time.Minute
	minPasswordRunes     = 8
	maxPasswordRunes     = 64
	resetTokenPlaceholder = "••••••"
)

// resetOutcome 是重置密码请求的处理结果（不区分“账号不存在”和“令牌错误”，避免枚举账号）。
type resetOutcome int

const (
	outcomeOK resetOutcome = iota
	outcomeBadToken
	outcomeLocked
	outcomeWeakPassword
)

type userRecord struct {
	Username     string
	DisplayName  string
	Role         string // "user" 或 "admin"
	PasswordHash []byte
}

type sessionRecord struct {
	Username  string
	ExpiresAt time.Time
}

type resetRecord struct {
	Token     string
	ExpiresAt time.Time
	Used      bool
}

type mailMessage struct {
	ID        int       `json:"id"`
	Subject   string    `json:"subject"`
	Body      string    `json:"body"`
	CreatedAt time.Time `json:"createdAt"`
}

type attemptRecord struct {
	Failures    []time.Time
	LockedUntil time.Time
}

// store 是进程内的账号存储（内存态、无数据库），所有可变状态由 mu 保护。
type store struct {
	mu        sync.Mutex
	flag      string
	users     map[string]*userRecord
	sessions  map[string]*sessionRecord
	resets    map[string]*resetRecord
	mailboxes map[string][]mailMessage
	attempts  map[string]*attemptRecord
	mailSeq   int
}

// newStore 初始化账号：演示用户 alice 使用固定开发口令；管理员 admin 的口令在启动时随机
// 生成且不落盘、不打印，只能通过“忘记密码 → 重置令牌”流程重新设置。
func newStore(flag string) *store {
	aliceHash, err := bcrypt.GenerateFromPassword([]byte("alice123456"), bcrypt.DefaultCost)
	if err != nil {
		panic(err)
	}
	adminPassword := randomHex(24)
	adminHash, err := bcrypt.GenerateFromPassword([]byte(adminPassword), bcrypt.DefaultCost)
	if err != nil {
		panic(err)
	}
	return &store{
		flag: flag,
		users: map[string]*userRecord{
			"alice": {
				Username:     "alice",
				DisplayName:  "Alice Chen",
				Role:         "user",
				PasswordHash: aliceHash,
			},
			"admin": {
				Username:     "admin",
				DisplayName:  "平台管理员",
				Role:         "admin",
				PasswordHash: adminHash,
			},
		},
		sessions:  make(map[string]*sessionRecord),
		resets:    make(map[string]*resetRecord),
		mailboxes: make(map[string][]mailMessage),
		attempts:  make(map[string]*attemptRecord),
	}
}

func randomHex(nBytes int) string {
	buf := make([]byte, nBytes)
	if _, err := rand.Read(buf); err != nil {
		panic(err)
	}
	return hex.EncodeToString(buf)
}

func (s *store) authenticate(username, password string) (*userRecord, bool) {
	s.mu.Lock()
	user := s.users[username]
	s.mu.Unlock()
	if user == nil || password == "" || len(password) > 256 {
		return nil, false
	}
	// 账号不存在时也做一次等价的 bcrypt 比较，避免通过响应时间枚举账号。
	if err := bcrypt.CompareHashAndPassword(user.PasswordHash, []byte(password)); err != nil {
		return nil, false
	}
	return user, true
}

func (s *store) userExists(username string) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	_, ok := s.users[username]
	return ok
}

func (s *store) publicUser(username string) (ginPublicUser, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	user := s.users[username]
	if user == nil {
		return ginPublicUser{}, false
	}
	return ginPublicUser{Username: user.Username, DisplayName: user.DisplayName, Role: user.Role}, true
}

// ginPublicUser 是回显给前端的账号信息（不含口令哈希）。
type ginPublicUser struct {
	Username    string `json:"username"`
	DisplayName string `json:"displayName"`
	Role        string `json:"role"`
}

func (s *store) createSession(username string) (string, error) {
	sessionID := randomHex(32)
	s.mu.Lock()
	defer s.mu.Unlock()
	s.sessions[sessionID] = &sessionRecord{Username: username, ExpiresAt: time.Now().Add(sessionTTL)}
	return sessionID, nil
}

func (s *store) sessionUser(sessionID string) (*ginPublicUser, bool) {
	if sessionID == "" {
		return nil, false
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	sess := s.sessions[sessionID]
	if sess == nil {
		return nil, false
	}
	if time.Now().After(sess.ExpiresAt) {
		delete(s.sessions, sessionID)
		return nil, false
	}
	user := s.users[sess.Username]
	if user == nil {
		return nil, false
	}
	return &ginPublicUser{Username: user.Username, DisplayName: user.DisplayName, Role: user.Role}, true
}

func (s *store) destroySession(sessionID string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	delete(s.sessions, sessionID)
}

// issueReset 为指定账号生成重置令牌，并投递到该账号的站内信箱。
// 令牌本身只出现在信箱正文里：申请人只能看到自己信箱，看不到别人的令牌。
func (s *store) issueReset(username string) {
	token := issueResetToken()
	now := time.Now()
	s.mu.Lock()
	defer s.mu.Unlock()
	if _, ok := s.users[username]; !ok {
		return
	}
	s.resets[username] = &resetRecord{Token: token, ExpiresAt: now.Add(resetTokenTTL)}
	s.mailSeq++
	s.mailboxes[username] = append(s.mailboxes[username], mailMessage{
		ID:      s.mailSeq,
		Subject: "【Polaris】密码重置令牌",
		Body: fmt.Sprintf("您申请了密码重置。本次重置令牌为 %s，%d 分钟内有效，仅可使用一次。如非本人操作，请忽略本通知。",
			token, int(resetTokenTTL/time.Minute)),
		CreatedAt: now,
	})
}

// mailboxOf 返回账号站内信箱的副本（按时间倒序）。
func (s *store) mailboxOf(username string) []mailMessage {
	s.mu.Lock()
	defer s.mu.Unlock()
	src := s.mailboxes[username]
	out := make([]mailMessage, 0, len(src))
	for i := len(src) - 1; i >= 0; i-- {
		out = append(out, src[i])
	}
	return out
}

// resetPassword 校验令牌并重置口令。
// 同一账号在 10 分钟内累计 5 次失败（令牌不存在 / 已过期 / 不匹配）后锁定 10 分钟。
// 锁定计数依赖本函数被正确调用——它是本场景的“正常防线”，并不存在绕过。
func (s *store) resetPassword(username, token, newPassword string) resetOutcome {
	s.mu.Lock()
	defer s.mu.Unlock()

	now := time.Now()
	att := s.attempts[username]
	if att == nil {
		att = &attemptRecord{}
		s.attempts[username] = att
	}
	if now.Before(att.LockedUntil) {
		return outcomeLocked
	}
	// 丢弃时间窗口之外的失败记录
	kept := att.Failures[:0]
	for _, at := range att.Failures {
		if now.Sub(at) < resetFailureWindow {
			kept = append(kept, at)
		}
	}
	att.Failures = kept

	recordFailure := func(outcome resetOutcome) resetOutcome {
		att.Failures = append(att.Failures, now)
		if len(att.Failures) >= maxResetFailures {
			att.LockedUntil = now.Add(resetFailureWindow)
			att.Failures = nil
		}
		return outcome
	}

	user := s.users[username]
	if user == nil {
		return recordFailure(outcomeBadToken)
	}
	rec := s.resets[username]
	if rec == nil || rec.Used || rec.Token == "" || now.After(rec.ExpiresAt) {
		return recordFailure(outcomeBadToken)
	}
	if subtle.ConstantTimeCompare([]byte(token), []byte(rec.Token)) != 1 {
		return recordFailure(outcomeBadToken)
	}

	runes := []rune(newPassword)
	if len(runes) < minPasswordRunes || len(runes) > maxPasswordRunes {
		return outcomeWeakPassword
	}
	hash, err := bcrypt.GenerateFromPassword([]byte(newPassword), bcrypt.DefaultCost)
	if err != nil {
		return outcomeWeakPassword
	}

	// 成功：更新口令、令牌一次性作废、清空失败计数、踢掉该账号已有会话。
	user.PasswordHash = hash
	rec.Used = true
	att.Failures = nil
	att.LockedUntil = time.Time{}
	for id, sess := range s.sessions {
		if sess.Username == username {
			delete(s.sessions, id)
		}
	}
	return outcomeOK
}