resource "google_service_account" "orders" { account_id = "orders-svc" }
resource "google_service_account" "publisher" { account_id = "publisher-svc" }
resource "google_service_account" "pos" { account_id = "pos-adapter-svc" }
resource "google_service_account" "notif" { account_id = "notifications-svc" }
resource "google_service_account" "frontend" { account_id = "frontend-svc" }
resource "google_service_account" "pusher" { account_id = "pubsub-push" }

locals {
  runtime_sas = {
    orders    = google_service_account.orders
    publisher = google_service_account.publisher
    pos       = google_service_account.pos
    notif     = google_service_account.notif
    frontend  = google_service_account.frontend
  }
  mongo_users = {
    orders    = google_service_account.orders
    publisher = google_service_account.publisher
    pos       = google_service_account.pos
    notif     = google_service_account.notif
  }
}

resource "google_secret_manager_secret_iam_member" "mongo" {
  for_each  = local.mongo_users
  secret_id = "mongo-uri"
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${each.value.email}"
}

resource "google_pubsub_topic_iam_member" "publisher" {
  topic  = google_pubsub_topic.events.id
  role   = "roles/pubsub.publisher"
  member = "serviceAccount:${google_service_account.publisher.email}"
}
