"""首页、发票导入、健康检查与通关校验。"""

from __future__ import annotations

import json

from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import render
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_POST, require_safe

from .flag import verify_candidate
from .xml_import import (
    MAX_XML_BYTES,
    SAMPLE_XML,
    InvoiceImportError,
    InvoiceXMLTooLargeError,
    parse_invoice,
)

APP_NAME = "InvoiceFlow"
MAX_FILENAME_CHARS = 120
MAX_VERIFY_BODY_BYTES = 8192


def _render_page(
    request: HttpRequest,
    *,
    xml_text: str | None = None,
    invoice=None,
    error: str | None = None,
    source_label: str = "",
    source_detail: str = "",
    status: int = 200,
) -> HttpResponse:
    context = {
        "xml_text": SAMPLE_XML if xml_text is None else xml_text,
        "invoice": invoice,
        "error": error,
        "source_label": source_label,
        "source_detail": source_detail,
    }
    response = render(request, "billing/index.html", context, status=status)
    # 导入结果可能包含用户提交的票据内容；禁止浏览器/中间缓存保存页面。
    response["Cache-Control"] = "no-store"
    return response


def _clean_filename(name: str | None) -> str:
    """仅用于页面展示：去掉路径与控制字符并限制长度，不参与磁盘路径。"""

    base = (name or "").replace("\\", "/").rsplit("/", 1)[-1]
    base = "".join(ch for ch in base if ch.isprintable())
    base = base.strip()[:MAX_FILENAME_CHARS]
    return base or "未命名文件"


def _displayable_upload(raw: bytes) -> str:
    """上传成功后尽量回填到编辑框；非 UTF-8 报文保留示例文本。"""

    if len(raw) > MAX_XML_BYTES:
        return SAMPLE_XML
    try:
        decoded = raw.decode("utf-8")
    except UnicodeDecodeError:
        return SAMPLE_XML
    return decoded if decoded.strip() else SAMPLE_XML


def _normalized(value: str) -> str:
    return value.replace("\r\n", "\n").replace("\r", "\n").strip()


@require_safe
def index(request: HttpRequest) -> HttpResponse:
    return _render_page(request)


@require_POST
def import_invoice(request: HttpRequest) -> HttpResponse:
    upload = request.FILES.get("invoice_file")
    submitted_text = request.POST.get("xml_text", "")
    error: str | None = None
    invoice = None
    source_label = "在线编辑"
    source_detail = ""
    editor_text = submitted_text
    status = 200

    if upload is not None:
        upload_name = _clean_filename(upload.name)
        source_label = "上传文件"
        source_detail = upload_name
        raw = upload.read(MAX_XML_BYTES + 1)
        if len(raw) > MAX_XML_BYTES:
            status = 413
            error = "XML 报文超过 256 KB 限制，请精简后重试。"
            editor_text = SAMPLE_XML
        elif not raw.strip():
            status, error = 400, "所选 XML 文件为空，请重新选择文件或直接编辑发票报文。"
        else:
            editor_text = _displayable_upload(raw)
            try:
                invoice = parse_invoice(raw)
            except InvoiceXMLTooLargeError as exc:
                status, error = 413, str(exc)
            except InvoiceImportError as exc:
                status = 400
                error = f"上传文件「{upload_name}」未能导入：{exc}"
    else:
        if len(submitted_text.encode("utf-8")) > MAX_XML_BYTES:
            status = 413
            error = "XML 报文超过 256 KB 限制，请精简后重试。"
            editor_text = SAMPLE_XML
        elif not submitted_text.strip():
            status, error = 400, "请粘贴发票 XML 内容或选择一个 XML 文件。"
        else:
            if _normalized(submitted_text) == _normalized(SAMPLE_XML):
                source_label = "示例报文"
            try:
                invoice = parse_invoice(submitted_text.encode("utf-8"))
            except InvoiceXMLTooLargeError as exc:
                status, error = 413, str(exc)
                editor_text = SAMPLE_XML
            except InvoiceImportError as exc:
                status, error = 400, str(exc)

    return _render_page(
        request,
        xml_text=editor_text,
        invoice=invoice,
        error=error,
        source_label=source_label if invoice is not None else "",
        source_detail=source_detail if invoice is not None else "",
        status=status,
    )


@require_safe
def healthz(request: HttpRequest) -> JsonResponse:
    response = JsonResponse({"status": "UP", "app": APP_NAME})
    response["Cache-Control"] = "no-store"
    return response


@csrf_exempt
def verify(request: HttpRequest) -> JsonResponse:
    if request.method != "POST":
        response = JsonResponse({"passed": False}, status=405)
        response["Allow"] = "POST"
        return response

    if len(request.body) > MAX_VERIFY_BODY_BYTES:
        return JsonResponse({"passed": False})

    try:
        payload = json.loads(request.body.decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        payload = None

    candidate = payload.get("flag") if isinstance(payload, dict) else None
    passed = verify_candidate(candidate)
    if passed is None:
        response = JsonResponse({"passed": False}, status=503)
    else:
        response = JsonResponse({"passed": bool(passed)})
    response["Cache-Control"] = "no-store"
    return response
