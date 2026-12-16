# Solo si hay dominio: api.<domain> va a Apigee y ops.<domain> al frontend con IAP.

resource "google_compute_global_address" "edge" {
  count      = local.edge ? 1 : 0
  name       = "pedidos-edge"
  depends_on = [google_project_service.extra]
}

resource "google_compute_managed_ssl_certificate" "edge" {
  count = local.edge ? 1 : 0
  name  = "pedidos-cert-${substr(md5(local.api_host), 0, 6)}"
  managed { domains = [local.api_host, local.ops_host] }
  lifecycle { create_before_destroy = true }
}

# Cloud Armor necesita cuota; los proyectos nuevos tienen 0. Se activa cuando la den.
variable "cloud_armor" { default = false }
variable "waf_preconfigurado" { default = false }

resource "google_compute_security_policy" "waf" {
  count = local.edge && var.cloud_armor ? 1 : 0
  name  = "pedidos-waf"

  dynamic "rule" {
    for_each = var.waf_preconfigurado ? {
      1000 = ["sqli-v33-stable", "Inyección SQL"]
      1001 = ["xss-v33-stable", "XSS"]
    } : {}
    content {
      action   = "deny(403)"
      priority = rule.key
      match {
        expr { expression = "evaluatePreconfiguredWaf('${rule.value[0]}', {'sensitivity': 1})" }
      }
      description = rule.value[1]
    }
  }
  rule {
    action   = "throttle"
    priority = 2000
    match {
      versioned_expr = "SRC_IPS_V1"
      config { src_ip_ranges = ["*"] }
    }
    rate_limit_options {
      conform_action = "allow"
      exceed_action  = "deny(429)"
      enforce_on_key = "IP"
      rate_limit_threshold {
        count        = 5000
        interval_sec = 60
      }
    }
    description = "5000 solicitudes por minuto por IP (deja pasar la prueba de carga)"
  }
  rule {
    action   = "allow"
    priority = 2147483647
    match {
      versioned_expr = "SRC_IPS_V1"
      config { src_ip_ranges = ["*"] }
    }
    description = "Todo lo demás pasa"
  }
}

resource "google_compute_region_network_endpoint_group" "orders" {
  count                 = local.edge && !local.apigee ? 1 : 0
  name                  = "orders-neg"
  region                = var.region
  network_endpoint_type = "SERVERLESS"
  cloud_run { service = google_cloud_run_v2_service.orders.name }
}

resource "google_compute_region_network_endpoint_group" "frontend" {
  count                 = local.edge ? 1 : 0
  name                  = "frontend-neg"
  region                = var.region
  network_endpoint_type = "SERVERLESS"
  cloud_run { service = google_cloud_run_v2_service.frontend.name }
}

resource "google_compute_backend_service" "api" {
  count                 = local.edge ? 1 : 0
  name                  = "pedidos-api"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  protocol              = "HTTPS"
  security_policy       = var.cloud_armor ? google_compute_security_policy.waf[0].id : null
  backend {
    group = local.apigee ? google_compute_region_network_endpoint_group.apigee[0].id : google_compute_region_network_endpoint_group.orders[0].id
  }
}

resource "google_compute_backend_service" "ops" {
  count                 = local.edge ? 1 : 0
  name                  = "pedidos-ops"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  protocol              = "HTTPS"
  security_policy       = var.cloud_armor ? google_compute_security_policy.waf[0].id : null
  backend { group = google_compute_region_network_endpoint_group.frontend[0].id }
  iap {
    enabled              = true
    oauth2_client_id     = var.iap_client_id != "" ? var.iap_client_id : null
    oauth2_client_secret = var.iap_client_secret != "" ? var.iap_client_secret : null
  }
}

resource "google_iap_web_backend_service_iam_member" "ops" {
  for_each            = local.edge ? toset(var.iap_members) : toset([])
  web_backend_service = google_compute_backend_service.ops[0].name
  role                = "roles/iap.httpsResourceAccessor"
  member              = each.value
}

resource "google_compute_url_map" "edge" {
  count           = local.edge ? 1 : 0
  name            = "pedidos-edge"
  default_service = google_compute_backend_service.ops[0].id

  host_rule {
    hosts        = [local.api_host]
    path_matcher = "api"
  }
  host_rule {
    hosts        = [local.ops_host]
    path_matcher = "ops"
  }
  path_matcher {
    name            = "api"
    default_service = google_compute_backend_service.api[0].id
  }
  path_matcher {
    name            = "ops"
    default_service = google_compute_backend_service.ops[0].id
  }
}

resource "google_compute_target_https_proxy" "edge" {
  count            = local.edge ? 1 : 0
  name             = "pedidos-https"
  url_map          = google_compute_url_map.edge[0].id
  ssl_certificates = [google_compute_managed_ssl_certificate.edge[0].id]
}

resource "google_compute_global_forwarding_rule" "edge" {
  count                 = local.edge ? 1 : 0
  name                  = "pedidos-https"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  target                = google_compute_target_https_proxy.edge[0].id
  ip_address            = google_compute_global_address.edge[0].id
  port_range            = "443"
}

output "edge_ip" { value = local.edge ? google_compute_global_address.edge[0].address : null }
output "api_url" { value = local.edge ? "https://${local.api_host}" : null }
output "ops_url" { value = local.edge ? "https://${local.ops_host}" : null }
