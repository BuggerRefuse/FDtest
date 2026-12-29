"""URL routes for the workbench teaching application."""
from django.urls import path

from . import views

urlpatterns = [
    path("", views.home, name="home"),
    path("healthz", views.healthz, name="healthz"),
    path("api/preferences", views.preferences_api, name="preferences-api"),
    path("api/preferences/export", views.export_view, name="preferences-export"),
    path("api/preferences/import", views.import_view, name="preferences-import"),
    path("verify", views.verify, name="verify"),
]
