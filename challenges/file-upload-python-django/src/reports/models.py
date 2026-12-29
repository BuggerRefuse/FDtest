"""ReportDesk 数据模型。"""

from __future__ import annotations

import uuid
from pathlib import Path

from django.db import models

from .processing import KIND_CHOICES, KIND_OTHER, KIND_PROCESSOR


def processor_upload_to(instance, filename: str) -> str:
    """使用随机名称保存上传文件，保留清洗后的扩展名。"""
    suffix = Path(filename).suffix.lower()
    safe_suffix = "".join(
        char for char in suffix if char.isascii() and (char.isalnum() or char == ".")
    )[:12]
    return f"files/{uuid.uuid4().hex}{safe_suffix}"


class UploadedFile(models.Model):
    original_name = models.CharField(max_length=255)
    file = models.FileField(upload_to=processor_upload_to, max_length=300)
    kind = models.CharField(max_length=16, choices=KIND_CHOICES, default=KIND_OTHER)
    size = models.PositiveBigIntegerField(default=0)
    uploaded_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-uploaded_at", "-id"]

    @property
    def path(self) -> Path:
        return Path(self.file.path)

    @property
    def is_processor(self) -> bool:
        return self.kind == KIND_PROCESSOR

    @property
    def size_display(self) -> str:
        if self.size < 1024:
            return f"{self.size} B"
        if self.size < 1024 * 1024:
            return f"{self.size / 1024:.1f} KB"
        return f"{self.size / (1024 * 1024):.1f} MB"


class ReportRun(models.Model):
    source = models.ForeignKey(
        UploadedFile, on_delete=models.CASCADE, related_name="runs"
    )
    stdout = models.TextField(blank=True)
    stderr = models.TextField(blank=True)
    exit_code = models.IntegerField(default=0)
    timed_out = models.BooleanField(default=False)
    duration_ms = models.PositiveIntegerField(default=0)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-created_at", "-id"]

    @property
    def status_label(self) -> str:
        if self.timed_out:
            return "超时"
        if self.exit_code == 0:
            return "成功"
        return "失败"

    @property
    def status_class(self) -> str:
        if self.timed_out:
            return "warn"
        if self.exit_code == 0:
            return "ok"
        return "error"
