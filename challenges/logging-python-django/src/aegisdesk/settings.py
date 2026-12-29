"""AegisDesk 运维支持台的 Django 配置。

这是一个无状态、无数据库的单体业务应用：
- 生产模式运行（DEBUG=False），模板自动转义开启；
- 会话使用签名 Cookie 后端（signed_cookies），不依赖数据库或缓存服务；
- 仅保留静态文件、会话与 CSRF 所需组件；
- /verify 只返回布尔值，Flag 只由应用进程从 /app/flag 读取。
"""

import os
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent

# 仅用于本地教学环境的默认值；调度器可通过环境变量提供独立密钥。
SECRET_KEY = os.environ.get(
    "DJANGO_SECRET_KEY", "aegisdesk-local-demo-only-change-me"
)

DEBUG = False

# 调度器/反代可能使用任意内部主机名访问；本服务只通过业务页面与 /verify 暴露。
ALLOWED_HOSTS = ["*"]

INSTALLED_APPS = [
    "django.contrib.staticfiles",
    "desk.apps.DeskConfig",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "whitenoise.middleware.WhiteNoiseMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]

ROOT_URLCONF = "aegisdesk.urls"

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

WSGI_APPLICATION = "aegisdesk.wsgi.application"

# 本场景不使用数据库：会话数据直接签名后存放在 Cookie 里。
DATABASES = {}

SESSION_ENGINE = "django.contrib.sessions.backends.signed_cookies"
SESSION_COOKIE_NAME = "aegisdesk_session"
SESSION_COOKIE_HTTPONLY = True
SESSION_COOKIE_SAMESITE = "Lax"
SESSION_COOKIE_AGE = 30 * 60
SESSION_SAVE_EVERY_REQUEST = False

LANGUAGE_CODE = "zh-hans"
TIME_ZONE = "Asia/Shanghai"
USE_I18N = True
USE_TZ = True

STATIC_URL = "/static/"
STATIC_ROOT = BASE_DIR / "staticfiles"

# 请求体上限：JSON 接口在视图中限制 4 KB；Django 级上限留出余量。
DATA_UPLOAD_MAX_MEMORY_SIZE = 64 * 1024
FILE_UPLOAD_MAX_MEMORY_SIZE = 64 * 1024
DATA_UPLOAD_MAX_NUMBER_FIELDS = 32

DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

# 基础安全响应头；本地教学使用 HTTP，因此不强制 HTTPS / HSTS。
SECURE_CONTENT_TYPE_NOSNIFF = True
X_FRAME_OPTIONS = "DENY"
SECURE_REFERRER_POLICY = "same-origin"
SECURE_CROSS_ORIGIN_OPENER_POLICY = "same-origin"

CSRF_COOKIE_SAMESITE = "Lax"
CSRF_COOKIE_HTTPONLY = True