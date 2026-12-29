"""ReportDesk 路由。"""

from django.urls import path

from reports import views

urlpatterns = [
    path("", views.dashboard, name="dashboard"),
    path("upload/", views.upload_file, name="upload"),
    path("files/<int:pk>/run/", views.run_file, name="run-file"),
    path("runs/<int:pk>/", views.run_detail, name="run-detail"),
    path("healthz", views.healthz, name="healthz"),
    path("verify", views.verify, name="verify"),
]
