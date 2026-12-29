"""票流电子发票导入的 Django 配置。

这是一个无状态、无数据库的单页业务应用：
- 生产模式运行（DEBUG=False），模板自动转义开启；
- 仅保留静态文件与 CSRF 所需组件；
- /verify 只返回布尔值，Flag 只由应用进程从 /app/flag 读取。
"""

import os
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent

# 仅用于本地教学环境的默认值；调度器可通过环境变量提供独立密钥。
SECRET_KEY = os.environ.get(
    "DJANGO_SECRET_KEY", "invoiceflow-local-demo-only-change-me"
)

DEBUG = False

# 调度器/反代可能使用任意内部主机名访问；本服务只通过 /verify 与业务页面暴露。
ALLOWED_HOSTS = ["*"]

INSTALLED_APPS = [
    "django.contrib.staticfiles",
    "billing.apps.BillingConfig",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "whitenoise.middleware.WhiteNoiseMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]

ROOT_URLCONF = "invoiceflow.urls"

TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [
                "django.template.context_processors.request",
            ],
        },
    },
]

WSGI_APPLICATION = "invoiceflow.wsgi.application"

# 本场景不使用数据库、会话或账号体系。
DATABASES = {}

LANGUAGE_CODE = "zh-hans"
TIME_ZONE = "Asia/Shanghai"
USE_I18N = True
USE_TZ = True

STATIC_URL = "/static/"
STATIC_ROOT = BASE_DIR / "staticfiles"

# 请求与 XML 报文的体积上限：输入限制在视图中为 256 KB；Django 级上限留出编码余量。
DATA_UPLOAD_MAX_MEMORY_SIZE = 2 * 1024 * 1024
FILE_UPLOAD_MAX_MEMORY_SIZE = 2 * 1024 * 1024
DATA_UPLOAD_MAX_NUMBER_FIELDS = 32

DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

# 基础安全响应头；本地教学使用 HTTP，因此不强制 HTTPS / HSTS。
SECURE_CONTENT_TYPE_NOSNIFF = True
X_FRAME_OPTIONS = "DENY"
SECURE_REFERRER_POLICY = "same-origin"
SECURE_CROSS_ORIGIN_OPENER_POLICY = "same-origin"

CSRF_COOKIE_SAMESITE = "Lax"
CSRF_COOKIE_HTTPONLY = True
