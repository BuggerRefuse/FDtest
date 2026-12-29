package com.cnsrange.csrf.model;

import java.time.Instant;

/**
 * 一条用户反馈（待管理员预览的 HTML 内容）。
 *
 * <p>预览令牌与提交内容只保留在服务端内存；状态查询 DTO 不会返回内容与令牌。</p>
 */
public final class Submission {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_PROCESSING = "processing";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_VIEWED = "viewed";
    public static final String STATUS_FAILED = "failed";

    private final String id;
    private final String previewToken;
    private final String title;
    private final String content;
    private final Instant createdAt;

    private volatile String status = STATUS_PENDING;
    private volatile Instant processedAt;
    private volatile DeliveryRecord delivery;
    private volatile String error;

    public Submission(String id, String previewToken, String title, String content, Instant createdAt) {
        this.id = id;
        this.previewToken = previewToken;
        this.title = title;
        this.content = content;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getPreviewToken() {
        return previewToken;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(Instant processedAt) {
        this.processedAt = processedAt;
    }

    public DeliveryRecord getDelivery() {
        return delivery;
    }

    public void setDelivery(DeliveryRecord delivery) {
        this.delivery = delivery;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public boolean isTerminal() {
        return STATUS_COMPLETED.equals(status) || STATUS_VIEWED.equals(status) || STATUS_FAILED.equals(status);
    }
}
