from django.urls import path

from billing import views

urlpatterns = [
    path("", views.index, name="index"),
    path("invoices/import/", views.import_invoice, name="import-invoice"),
    path("healthz", views.healthz, name="healthz"),
    path("verify", views.verify, name="verify"),
]
