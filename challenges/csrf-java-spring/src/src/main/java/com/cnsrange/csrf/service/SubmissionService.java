package com.cnsrange.csrf.service;

import com.cnsrange.csrf.model.DeliveryRecord;
import com.cnsrange.csrf.model.Submission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 反馈提交、管理员预览队列与状态存储（全部在内存）。
 *
 * <p>内存模型：单实例、低并发；使用 synchronized 保护状态迁移，使用阻塞队列把新反馈交给
 * 唯一的管理员预览机器人线程。</p>
 */
@Service
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);

    public static final int MAX_TITLE_LENGTH = 80;
    public static final int MAX_CONTENT_LENGTH = 20_000;

    /** 待预览队列上限，防止机器人被大量提交拖垮。 */
    private static final int MAX_PENDING = 8;
    /** 已保留提交记录上限；超出时淘汰最早的已结束记录。 */
    private static final int MAX_STORED = 400;
    /** 每个来源 IP 每分钟最多提交次数。 */
    private static final int RATE_LIMIT_PER_WINDOW = 30;
    private static final long RATE_WINDOW_MILLIS = 60_000L;

    private final Map<String, Submission> submissions = new LinkedHashMap<>();
    private final BlockingQueue<String> queue = new LinkedBlockingQueue<>();
    private final Map<String, Deque<Long>> submissionsByClient = new HashMap<>();
    private final SecureRandom random = new SecureRandom();

    /**
     * 校验并接收一条反馈。成功返回后的 {@link Submission} 仍在 pending 状态，随后由机器人异步处理。
     */
    public Submission create(String title, String content, String clientKey) {
        String cleanTitle = title == null ? "" : title.strip();
        String body = content == null ? "" : content;

        if (cleanTitle.isEmpty()) {
            throw new RejectedException("请填写反馈主题");
        }
        if (cleanTitle.length() > MAX_TITLE_LENGTH) {
            throw new RejectedException("反馈主题不能超过 " + MAX_TITLE_LENGTH + " 个字符");
        }
        if (body.isBlank()) {
            throw new RejectedException("请填写反馈内容");
        }
        if (body.length() > MAX_CONTENT_LENGTH) {
            throw new RejectedException("反馈内容不能超过 " + MAX_CONTENT_LENGTH + " 个字符");
        }

        String client = (clientKey == null || clientKey.isBlank()) ? "unknown" : clientKey;

        synchronized (this) {
            if (queue.size() >= MAX_PENDING) {
                throw new QueueFullException("当前待预览内容较多，请稍后再试");
            }
            long now = System.currentTimeMillis();
            Deque<Long> timestamps = submissionsByClient.computeIfAbsent(client, key -> new ArrayDeque<>());
            while (!timestamps.isEmpty() && now - timestamps.peekFirst() >= RATE_WINDOW_MILLIS) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= RATE_LIMIT_PER_WINDOW) {
                throw new RateLimitedException("提交过于频繁，请稍后再试");
            }
            timestamps.addLast(now);

            while (submissions.size() >= MAX_STORED && evictOldestFinishedLocked()) {
                // 只淘汰已结束的记录；未结束的记录最多 MAX_PENDING 条，不会导致无限增长
            }

            String id = randomHex(16);
            String token = randomHex(24);
            Submission submission = new Submission(id, token, cleanTitle, body, Instant.now());
            submissions.put(id, submission);
            queue.offer(id);
            log.info("收到新反馈 id={}，已进入管理员预览队列（排队 {} 条）", shortId(id), queue.size());
            return submission;
        }
    }

    /** 机器人线程阻塞等待下一条待预览反馈；最多等待 500ms 以便响应停止信号。 */
    public String takeNextId() throws InterruptedException {
        return queue.poll(500, TimeUnit.MILLISECONDS);
    }

    public synchronized Submission find(String id) {
        if (id == null) {
            return null;
        }
        return submissions.get(id);
    }

    /** 仅供内部预览服务器调用：校验预览令牌后返回提交内容。 */
    public synchronized Submission findForPreview(String id, String token) {
        Submission submission = submissions.get(id);
        if (submission == null || token == null) {
            return null;
        }
        boolean matched = MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                submission.getPreviewToken().getBytes(StandardCharsets.UTF_8));
        return matched ? submission : null;
    }

    public synchronized void markProcessing(String id) {
        Submission submission = submissions.get(id);
        if (submission == null) {
            return;
        }
        if (Submission.STATUS_PENDING.equals(submission.getStatus())) {
            submission.setStatus(Submission.STATUS_PROCESSING);
            submission.setError(null);
        }
    }

    /** 管理员浏览器已加载预览页面，但页面没有触发任何受保护的状态变更。 */
    public synchronized void markViewed(String id) {
        Submission submission = submissions.get(id);
        if (submission == null) {
            return;
        }
        if (Submission.STATUS_COMPLETED.equals(submission.getStatus())
                || Submission.STATUS_FAILED.equals(submission.getStatus())) {
            return;
        }
        submission.setStatus(Submission.STATUS_VIEWED);
        submission.setProcessedAt(Instant.now());
        submission.setError(null);
    }

    /** 管理员浏览器已实际触发状态变更；记录服务端回执。 */
    public synchronized void recordDelivery(String id, DeliveryRecord delivery) {
        Submission submission = submissions.get(id);
        if (submission == null || delivery == null) {
            return;
        }
        submission.setStatus(Submission.STATUS_COMPLETED);
        submission.setDelivery(delivery);
        submission.setProcessedAt(delivery.at() == null ? Instant.now() : delivery.at());
        submission.setError(null);
        log.info("管理员浏览器已触发状态变更 id={}，方法={}，状态 Cookie 自动携带={}，管理员会话有效={}",
                shortId(id), delivery.httpMethod(), delivery.sessionCookieCarried(), delivery.adminSessionVerified());
    }

    public synchronized void markFailed(String id, String error) {
        Submission submission = submissions.get(id);
        if (submission == null) {
            return;
        }
        if (Submission.STATUS_COMPLETED.equals(submission.getStatus())
                || Submission.STATUS_VIEWED.equals(submission.getStatus())) {
            return;
        }
        submission.setStatus(Submission.STATUS_FAILED);
        submission.setError(error == null || error.isBlank() ? "管理员预览暂不可用" : error);
        submission.setProcessedAt(Instant.now());
    }

    public synchronized boolean isTerminal(String id) {
        Submission submission = submissions.get(id);
        return submission != null && submission.isTerminal();
    }

    public synchronized boolean isCompleted(String id) {
        Submission submission = submissions.get(id);
        return submission != null && Submission.STATUS_COMPLETED.equals(submission.getStatus());
    }

    public synchronized boolean isFailed(String id) {
        Submission submission = submissions.get(id);
        return submission != null && Submission.STATUS_FAILED.equals(submission.getStatus());
    }

    /** 对外的状态视图：不包含提交的 HTML 内容、预览令牌、管理员口令或 Flag。 */
    public synchronized Map<String, Object> toStatus(Submission submission) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", submission.getId());
        view.put("title", submission.getTitle());
        view.put("status", submission.getStatus());
        view.put("createdAt", submission.getCreatedAt());
        if (submission.getProcessedAt() != null) {
            view.put("processedAt", submission.getProcessedAt());
        }
        if (submission.getDelivery() != null) {
            view.put("delivery", submission.getDelivery());
        }
        if (submission.getError() != null) {
            view.put("error", submission.getError());
        }
        return view;
    }

    private boolean evictOldestFinishedLocked() {
        Iterator<Map.Entry<String, Submission>> iterator = submissions.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Submission> entry = iterator.next();
            if (entry.getValue().isTerminal()) {
                iterator.remove();
                return true;
            }
        }
        return false;
    }

    private String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        random.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }

    private String shortId(String id) {
        return id == null ? "-" : id.substring(0, Math.min(8, id.length()));
    }

    /** 请求校验失败（主题/内容为空、超长等）。 */
    public static class RejectedException extends RuntimeException {
        public RejectedException(String message) {
            super(message);
        }
    }

    /** 待预览队列已满。 */
    public static class QueueFullException extends RuntimeException {
        public QueueFullException(String message) {
            super(message);
        }
    }

    /** 来源提交过于频繁。 */
    public static class RateLimitedException extends RuntimeException {
        public RateLimitedException(String message) {
            super(message);
        }
    }
}
