resource "google_bigquery_dataset" "pedidos" {
  dataset_id                 = "pedidos"
  location                   = var.region
  delete_contents_on_destroy = true
  depends_on                 = [google_project_service.extra]
}

resource "google_bigquery_table" "events" {
  dataset_id          = google_bigquery_dataset.pedidos.dataset_id
  table_id            = "order_events"
  deletion_protection = false
  time_partitioning {
    type  = "DAY"
    field = "publish_time"
  }
  schema = jsonencode([
    { name = "subscription_name", type = "STRING" },
    { name = "message_id", type = "STRING" },
    { name = "publish_time", type = "TIMESTAMP" },
    { name = "data", type = "STRING" },
    { name = "attributes", type = "STRING" },
  ])
}

resource "google_bigquery_dataset_iam_member" "pubsub_writer" {
  dataset_id = google_bigquery_dataset.pedidos.dataset_id
  role       = "roles/bigquery.dataEditor"
  member     = local.pubsub_agent
}
