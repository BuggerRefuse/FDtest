"""Django settings for the workbench teaching application.

The application is intentionally stateless: there is no database, no login and no
session. Preferences live in the browser; the server only converts between a
Python mapping and an export string. Keeping the attack surface small makes the
intentional unsafe-deserialization flaw in ``workbench.views.import_view`` the
clear focus of the scenario.
"""
from __future__ import annotations

import os
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent

# Development-only key. Override DJANGO_SECRET_KEY when deploying the exercise
# behind a scheduler; the key does not protect any persistent data here.
SECRET_KEY = os.environ.get(
    "DJANGO_SECRET_KEY",
    "cns-range-dev-only-workbench-key-6f2d1c9a4b7e8f30-not-for-production",
)

# Scheduler instances are reached through arbitrary hostnames / reverse proxies.
ALLOWED_HOSTS = ["*"]

DEBUG = False

INSTALLED_APPS = [
    "workbench",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]

ROOT_URLCONF = "workbench.urls"

TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [],
        },
    },
]

WSGI_APPLICATION = "workbench.wsgi.application"

# No models, no sessions and no server-side preference storage are used.
DATABASES = {}

LANGUAGE_CODE = "zh-hans"
TIME_ZONE = "UTC"
USE_I18N = False
USE_TZ = False

DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

# JSON limits: the JSON request body is read into memory as-is. The default 2.5MB
# limit is kept; the flag can be read with a payload of only a few hundred bytes.
DATA_UPLOAD_MAX_MEMORY_SIZE = 2 * 1024 * 1024

# Basic response hardening. The vulnerable endpoint is the JSON import API, which
# is intentionally csrf_exempt because it is stateless and has no cookie session.
X_FRAME_OPTIONS = "DENY"
SECURE_CONTENT_TYPE_NOSNIFF = True
SECURE_REFERRER_POLICY = "no-referrer"
