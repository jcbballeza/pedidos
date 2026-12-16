resource "google_project_service" "cloudtrace" {
  service            = "cloudtrace.googleapis.com"
  disable_on_destroy = false
}

resource "google_project_service" "telemetry" {
  service            = "telemetry.googleapis.com"
  disable_on_destroy = false
}

resource "google_project_iam_member" "trazas" {
  for_each = {
    orders    = google_service_account.orders
    publisher = google_service_account.publisher
    pos       = google_service_account.pos
  }
  project = var.project_id
  role    = "roles/telemetry.tracesWriter"
  member  = "serviceAccount:${each.value.email}"
}
