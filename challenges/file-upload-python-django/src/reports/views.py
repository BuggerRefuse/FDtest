"""ReportDesk 页面与接口。"""

from __future__ import annotations

import hmac
import json
import os

from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import get_object_or_404, redirect, render
from django.urls import reverse
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_GET, require_POST

from .flag import get_flag
from .models import ReportRun, UploadedFile
from .processing import (
    KIND_DATA,
    KIND_OTHER,
    KIND_PROCESSOR,
    classify_upload,
    preview_csv,
    run_processor,
)


@require_GET
def dashboard(request: HttpRequest) -> HttpResponse:
    files = list(UploadedFile.objects.all()[:50])
    data_files = [item for item in files if item.kind == KIND_DATA]
    processor_files = [item for item in files if item.kind == KIND_PROCESSOR]
    other_files = [item for item in files if item.kind == KIND_OTHER]
    preview_cards = [
        {"file": item, "preview": preview_csv(item.path)} for item in data_files[:10]
    ]
    runs = list(ReportRun.objects.select_related("source").all()[:10])
    return render(
        request,
        "reports/dashboard.html",
        {
            "data_files": data_files,
            "preview_cards": preview_cards,
            "processor_files": processor_files,
            "other_files": other_files,
            "runs": runs,
        },
    )


@csrf_exempt
@require_POST
def upload_file(request: HttpRequest) -> HttpResponse:
    """接收文件上传。

    故意保留的漏洞：只检查请求中带有文件，不校验扩展名、MIME 类型或文件内容，
    因此 .py 等可执行脚本可以被直接上传并进入报表处理器列表。
    """
    upload = request.FILES.get("file")
    if upload is None:
        return render(
            request,
            "reports/message.html",
            {"title": "上传未完成", "message": "请选择要上传的文件后再提交。"},
            status=400,
        )
    original_name = os.path.basename(upload.name or "")[:255] or "未命名文件"
    kind = classify_upload(original_name)
    UploadedFile.objects.create(
        original_name=original_name,
        file=upload,
        kind=kind,
        size=upload.size or 0,
    )
    return redirect(f"{reverse('dashboard')}?uploaded=1#files")


@csrf_exempt
@require_POST
def run_file(request: HttpRequest, pk: int) -> HttpResponse:
    upload = get_object_or_404(UploadedFile, pk=pk)
    if upload.kind != KIND_PROCESSOR:
        return render(
            request,
            "reports/message.html",
            {"title": "无法生成报表", "message": "该文件不是报表处理器，无法生成报表。"},
            status=400,
        )
    result = run_processor(upload.path)
    run = ReportRun.objects.create(
        source=upload,
        stdout=result.stdout,
        stderr=result.stderr,
        exit_code=result.exit_code,
        timed_out=result.timed_out,
        duration_ms=result.duration_ms,
    )
    return redirect("run-detail", pk=run.pk)


@require_GET
def run_detail(request: HttpRequest, pk: int) -> HttpResponse:
    run = get_object_or_404(ReportRun.objects.select_related("source"), pk=pk)
    return render(request, "reports/result.html", {"run": run})


@require_GET
def healthz(request: HttpRequest) -> JsonResponse:
    return JsonResponse({"status": "UP", "app": "ReportDesk"})


@csrf_exempt
def verify(request: HttpRequest) -> JsonResponse:
    """平台通关校验：只返回布尔结果，不回显期望值。"""
    if request.method != "POST":
        return JsonResponse({"passed": False}, status=405)
    try:
        payload = json.loads(request.body.decode("utf-8"))
    except (ValueError, UnicodeDecodeError):
        return JsonResponse({"passed": False})
    submitted = payload.get("flag") if isinstance(payload, dict) else None
    expected = get_flag()
    if not isinstance(submitted, str) or not submitted or not expected:
        return JsonResponse({"passed": False})
    passed = hmac.compare_digest(submitted.encode("utf-8"), expected.encode("utf-8"))
    return JsonResponse({"passed": passed})
