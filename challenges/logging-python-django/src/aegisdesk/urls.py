from django.urls import path

from desk import views

urlpatterns = [
    path("", views.index, name="index"),
    path("recovery/", views.recovery_page, name="recovery"),
    path("console/", views.console_page, name="console"),
    path("audit/", views.audit_page, name="audit"),
    path("api/login", views.api_login, name="api-login"),
    path("api/logout", views.api_logout, name="api-logout"),
    path("api/me", views.api_me, name="api-me"),
    path("api/tickets", views.api_tickets, name="api-tickets"),
    path("api/recovery", views.api_recovery, name="api-recovery"),
    path("api/admin/flag", views.api_admin_flag, name="api-admin-flag"),
    path("healthz", views.healthz, name="healthz"),
    path("verify", views.verify, name="verify"),
]