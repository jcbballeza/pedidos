resource "google_pubsub_topic" "events" { name = "orders.events" }

locals {
  consumers = ["pos", "notif", "bq"]
}

resource "google_pubsub_topic" "dlq" {
  for_each = toset(local.consumers)
  name     = "orders.events.dlq-${each.key}"
}

resource "google_pubsub_subscription" "dlq_revision" {
  for_each = toset(local.consumers)
  name     = "dlq-${each.key}-revision"
  topic    = google_pubsub_topic.dlq[each.key].id
}

resource "google_pubsub_subscription" "pos" {
  name                    = "orders-pos"
  topic                   = google_pubsub_topic.events.id
  enable_message_ordering = true
  # Cambiar el filtro recrea la suscripción.
  filter               = "attributes.tipo = \"EstadoCambiado\""
  ack_deadline_seconds = 30

  push_config {
    push_endpoint = "${google_cloud_run_v2_service.pos.uri}/pubsub"
    oidc_token { service_account_email = google_service_account.pusher.email }
  }
  retry_policy {
    minimum_backoff = "10s"
    maximum_backoff = "300s"
  }
  dead_letter_policy {
    dead_letter_topic     = google_pubsub_topic.dlq["pos"].id
    max_delivery_attempts = 5
  }
}

resource "google_pubsub_subscription" "notif" {
  name                    = "orders-notif"
  topic                   = google_pubsub_topic.events.id
  enable_message_ordering = true
  ack_deadline_seconds    = 30

  push_config {
    push_endpoint = "${google_cloud_run_v2_service.notifications.uri}/pubsub"
    oidc_token { service_account_email = google_service_account.pusher.email }
  }
  retry_policy {
    minimum_backoff = "10s"
    maximum_backoff = "300s"
  }
  dead_letter_policy {
    dead_letter_topic     = google_pubsub_topic.dlq["notif"].id
    max_delivery_attempts = 5
  }
}

resource "google_pubsub_subscription" "bq" {
  name  = "orders-bq"
  topic = google_pubsub_topic.events.id

  bigquery_config {
    table          = "${google_bigquery_table.events.project}.${google_bigquery_table.events.dataset_id}.${google_bigquery_table.events.table_id}"
    write_metadata = true
  }
  dead_letter_policy {
    dead_letter_topic     = google_pubsub_topic.dlq["bq"].id
    max_delivery_attempts = 5
  }
  depends_on = [google_bigquery_dataset_iam_member.pubsub_writer]
}

resource "google_pubsub_topic_iam_member" "dlq_publish" {
  for_each = toset(local.consumers)
  topic    = google_pubsub_topic.dlq[each.key].id
  role     = "roles/pubsub.publisher"
  member   = local.pubsub_agent
}

resource "google_pubsub_subscription_iam_member" "dlq_ack" {
  for_each = {
    pos   = google_pubsub_subscription.pos.id
    notif = google_pubsub_subscription.notif.id
    bq    = google_pubsub_subscription.bq.id
  }
  subscription = each.value
  role         = "roles/pubsub.subscriber"
  member       = local.pubsub_agent
}
