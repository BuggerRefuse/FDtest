package main

import (
	"crypto/rand"
	"encoding/hex"
	"sync"
	"time"

	"golang.org/x/crypto/bcrypt"
)

const (
	sessionCookieName = "flowdesk_session"
	sessionTTL        = 30 * time.Minute

	// systemTaskID 是系统初始化任务的编号，也是 strconv.Atoi 失败时零值 "0" 指向的任务。
	systemTaskID = 0
)

type userRecord struct {
	ID           int
	Username     string
	DisplayName  string
	Role         string
	PasswordHash []byte
}

type sessionRecord struct {
	Username  string
	ExpiresAt time.Time
}

// taskRecord 是任务中心的完整任务记录；Result 只在详情接口返回。
type taskRecord struct {
	ID        int       `json:"id"`
	Title     string    `json:"title"`
	OwnerID   int       `json:"ownerId"`
	OwnerName string    `json:"owner"`
	Kind      string    `json:"kind"`
	Status    string    `json:"status"`
	Summary   string    `json:"summary"`
	Result    string    `json:"result,omitempty"`
	CreatedAt time.Time `json:"createdAt"`
	UpdatedAt time.Time `json:"updatedAt"`
}

// taskSummary 是任务列表使用的精简结构，不携带执行结果。
type taskSummary struct {
	ID        int       `json:"id"`
	Title     string    `json:"title"`
	Status    string    `json:"status"`
	Summary   string    `json:"summary"`
	UpdatedAt time.Time `json:"updatedAt"`
}

type store struct {
	mu       sync.Mutex
	flag     string
	users    map[string]*userRecord
	sessions map[string]*sessionRecord
	tasks    map[int]*taskRecord
}

// newStore 初始化演示账号 dev 与若干任务记录。
// 系统初始化任务（id=0，owner=system）的 result 中包含当前实例 Flag：
// 它是容器首次启动时由初始化流程写入“启动回执”的密钥信息，只应供系统自身与管理审计使用。
func newStore(flag string) *store {
	devHash, err := bcrypt.GenerateFromPassword([]byte("dev123456"), bcrypt.DefaultCost)
	if err != nil {
		panic(err)
	}
	now := time.Now()
	return &store{
		flag: flag,
		users: map[string]*userRecord{
			"dev": {
				ID:           1,
				Username:     "dev",
				DisplayName:  "林舟",
				Role:         "developer",
				PasswordHash: devHash,
			},
		},
		sessions: make(map[string]*sessionRecord),
		tasks: map[int]*taskRecord{
			systemTaskID: {
				ID:        systemTaskID,
				Title:     "系统初始化任务",
				OwnerID:   0,
				OwnerName: "system",
				Kind:      "system",
				Status:    "SUCCESS",
				Summary:   "FlowDesk 引导流程：配置装载、目录初始化与实例密钥装载",
				Result: "bootstrap: FlowDesk scheduler v1.0\n" +
					"[ok] 加载运行配置 /etc/flowdesk/flowdesk.conf\n" +
					"[ok] 初始化数据目录 /var/lib/flowdesk\n" +
					"[ok] 装载实例密钥: " + flag + "\n" +
					"[ok] 调度器通道就绪，等待业务任务接入",
				CreatedAt: now.Add(-90 * time.Second),
				UpdatedAt: now.Add(-60 * time.Second),
			},
			1: {
				ID:        1,
				Title:     "每日备份校验",
				OwnerID:   1,
				OwnerName: "林舟",
				Kind:      "user",
				Status:    "SUCCESS",
				Summary:   "校验 3 个备份分片，全部通过",
				Result:    "backup verify: 3/3 shards ok\nchecksum: verified\nelapsed: 4.2s",
				CreatedAt: now.Add(-3 * time.Hour),
				UpdatedAt: now.Add(-3*time.Hour + 5*time.Second),
			},
			2: {
				ID:        2,
				Title:     "搜索索引重建",
				OwnerID:   1,
				OwnerName: "林舟",
				Kind:      "user",
				Status:    "RUNNING",
				Summary:   "处理进度 62%（3,120 / 5,000 条文档）",
				Result:    "index rebuild in progress: 3120/5000 documents (62%)",
				CreatedAt: now.Add(-40 * time.Minute),
				UpdatedAt: now.Add(-2 * time.Minute),
			},
			3: {
				ID:        3,
				Title:     "过期会话清理",
				OwnerID:   1,
				OwnerName: "林舟",
				Kind:      "user",
				Status:    "SUCCESS",
				Summary:   "清理 128 条过期会话记录",
				Result:    "purge expired sessions: 128 removed\nremaining active sessions: 14",
				CreatedAt: now.Add(-5 * time.Hour),
				UpdatedAt: now.Add(-5*time.Hour + 2*time.Second),
			},
			4: {
				ID:        4,
				Title:     "日志归档打包",
				OwnerID:   1,
				OwnerName: "林舟",
				Kind:      "user",
				Status:    "FAILED",
				Summary:   "打包失败：目标磁盘配额不足",
				Result:    "archive failed: quota exceeded on /var/lib/flowdesk/archive\npartial file cleaned up",
				CreatedAt: now.Add(-24 * time.Hour),
				UpdatedAt: now.Add(-24*time.Hour + 30*time.Second),
			},
		},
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
	if err := bcrypt.CompareHashAndPassword(user.PasswordHash, []byte(password)); err != nil {
		return nil, false
	}
	return user, true
}

func (s *store) createSession(username string) string {
	sessionID := randomHex(32)
	s.mu.Lock()
	defer s.mu.Unlock()
	s.sessions[sessionID] = &sessionRecord{Username: username, ExpiresAt: time.Now().Add(sessionTTL)}
	return sessionID
}

func (s *store) sessionUser(sessionID string) (*userRecord, bool) {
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
	return user, true
}

func (s *store) destroySession(sessionID string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	delete(s.sessions, sessionID)
}

// listTasksFor 返回指定用户的业务任务（不含系统任务），按更新时间倒序。
func (s *store) listTasksFor(userID int) []taskSummary {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]taskSummary, 0, len(s.tasks))
	for _, t := range s.tasks {
		if t.OwnerID != userID {
			continue
		}
		out = append(out, taskSummary{ID: t.ID, Title: t.Title, Status: t.Status, Summary: t.Summary, UpdatedAt: t.UpdatedAt})
	}
	// 任务数量很少，用简单的插入排序按更新时间倒序，避免为了一个排序引入额外分支逻辑。
	for i := 1; i < len(out); i++ {
		for j := i; j > 0 && out[j].UpdatedAt.After(out[j-1].UpdatedAt); j-- {
			out[j], out[j-1] = out[j-1], out[j]
		}
	}
	return out
}

// taskByID 返回任务副本，避免调用方修改内部状态。
func (s *store) taskByID(id int) (taskRecord, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	task, ok := s.tasks[id]
	if !ok {
		return taskRecord{}, false
	}
	return *task, true
}

// systemTask 返回系统初始化任务（id=0）的副本。
func (s *store) systemTask() taskRecord {
	task, _ := s.taskByID(systemTaskID)
	return task
}