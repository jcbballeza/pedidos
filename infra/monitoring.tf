resource "google_logging_metric" "outbox_lag" {
  name            = "outbox_lag_ms"
  filter          = "resource.labels.service_name=\"publisher\" AND jsonPayload.message=\"evento publicado\""
  value_extractor = "EXTRACT(jsonPayload.lagMs)"
  metric_descriptor {
    metric_kind = "DELTA"
    value_type  = "DISTRIBUTION"
    unit        = "ms"
  }
  bucket_options {
    exponential_buckets {
      num_finite_buckets = 20
      growth_factor      = 2
      scale              = 10
    }
  }
}

resource "google_monitoring_notification_channel" "email" {
  display_name = "Correo del equipo"
  type         = "email"
  labels       = { email_address = var.alert_email }
}

resource "google_monitoring_alert_policy" "dlq" {
  display_name = "Hay mensajes en la cola de errores"
  combiner     = "OR"
  conditions {
    display_name = "Alguna cola dlq-*-revision con mensajes"
    condition_threshold {
      filter          = "resource.type=\"pubsub_subscription\" AND resource.labels.subscription_id=starts_with(\"dlq-\") AND metric.type=\"pubsub.googleapis.com/subscription/num_undelivered_messages\""
      comparison      = "COMPARISON_GT"
      threshold_value = 0
      duration        = "60s"
      aggregations {
        alignment_period   = "60s"
        per_series_aligner = "ALIGN_MAX"
      }
    }
  }
  notification_channels = [google_monitoring_notification_channel.email.id]
  documentation {
    mime_type = "text/markdown"
    content   = "Runbook: docs/observabilidad.md#runbook-mensajes-en-la-dlq. Revisa `dlq-*-revision`, identifica el consumidor por `CloudPubSubDeadLetterSourceSubscription`, corrige la causa y reprocesa."
  }
}

resource "google_monitoring_alert_policy" "latencia_orders" {
  display_name = "orders: p95 de latencia arriba del SLO"
  combiner     = "OR"
  conditions {
    display_name = "p95 > 500 ms durante 10 minutos"
    condition_threshold {
      filter          = "resource.type=\"cloud_run_revision\" AND resource.labels.service_name=\"orders\" AND metric.type=\"run.googleapis.com/request_latencies\""
      comparison      = "COMPARISON_GT"
      threshold_value = 500
      duration        = "600s"
      aggregations {
        alignment_period     = "60s"
        per_series_aligner   = "ALIGN_PERCENTILE_95"
        cross_series_reducer = "REDUCE_MAX"
        group_by_fields      = ["resource.labels.service_name"]
      }
    }
  }
  notification_channels = [google_monitoring_notification_channel.email.id]
  documentation {
    mime_type = "text/markdown"
    content   = "Runbook: docs/observabilidad.md#runbook-latencia-alta-en-orders. Revisa la revisión activa, el tráfico, las trazas lentas en Cloud Trace y el estado de Atlas."
  }
}

resource "google_monitoring_alert_policy" "errores_orders" {
  display_name = "orders: respuestas 5xx"
  combiner     = "OR"
  conditions {
    display_name = "Más de 5 respuestas 5xx en 5 minutos"
    condition_threshold {
      filter          = "resource.type=\"cloud_run_revision\" AND resource.labels.service_name=\"orders\" AND metric.type=\"run.googleapis.com/request_count\" AND metric.labels.response_code_class=\"5xx\""
      comparison      = "COMPARISON_GT"
      threshold_value = 5
      duration        = "0s"
      aggregations {
        alignment_period     = "300s"
        per_series_aligner   = "ALIGN_SUM"
        cross_series_reducer = "REDUCE_SUM"
        group_by_fields      = ["resource.labels.service_name"]
      }
    }
  }
  notification_channels = [google_monitoring_notification_channel.email.id]
  documentation {
    mime_type = "text/markdown"
    content   = "Runbook: docs/observabilidad.md#runbook-errores-5xx-en-orders. Si coincide con una liberación, regresa el tráfico a la revisión anterior."
  }
}
