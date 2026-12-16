# Apigee X de evaluación. Tarda de 30 a 90 minutos en crearse.

resource "google_apigee_organization" "org" {
  count               = local.apigee ? 1 : 0
  project_id          = var.project_id
  analytics_region    = var.apigee_analytics_region
  runtime_type        = "CLOUD"
  billing_type        = "EVALUATION"
  disable_vpc_peering = true
  depends_on          = [google_project_service.extra]
  timeouts { create = "90m" }
}

resource "google_apigee_instance" "main" {
  count                = local.apigee ? 1 : 0
  name                 = "pedidos-${var.region}"
  location             = var.region
  org_id               = google_apigee_organization.org[0].id
  consumer_accept_list = [var.project_id]
  timeouts { create = "90m" }
}

resource "google_apigee_environment" "eval" {
  count  = local.apigee ? 1 : 0
  name   = "eval"
  org_id = google_apigee_organization.org[0].id
}

resource "google_apigee_instance_attachment" "eval" {
  count       = local.apigee ? 1 : 0
  instance_id = google_apigee_instance.main[0].id
  environment = google_apigee_environment.eval[0].name
}

resource "google_apigee_envgroup" "api" {
  count     = local.apigee ? 1 : 0
  name      = "pedidos"
  hostnames = [local.api_host]
  org_id    = google_apigee_organization.org[0].id
}

resource "google_apigee_envgroup_attachment" "api" {
  count       = local.apigee ? 1 : 0
  envgroup_id = google_apigee_envgroup.api[0].id
  environment = google_apigee_environment.eval[0].name
}

resource "google_compute_region_network_endpoint_group" "apigee" {
  count                 = local.apigee ? 1 : 0
  name                  = "apigee-psc-neg"
  region                = var.region
  network_endpoint_type = "PRIVATE_SERVICE_CONNECT"
  psc_target_service    = google_apigee_instance.main[0].service_attachment
  network               = google_compute_network.vpc.id
  subnetwork            = google_compute_subnetwork.run.id
}

resource "google_service_account" "apigee" {
  count      = local.apigee ? 1 : 0
  account_id = "apigee-orders"
}

resource "google_cloud_run_v2_service_iam_member" "orders_from_apigee" {
  count    = local.apigee ? 1 : 0
  name     = google_cloud_run_v2_service.orders.name
  location = var.region
  role     = "roles/run.invoker"
  member   = "serviceAccount:${google_service_account.apigee[0].email}"
}

output "apigee_org" { value = local.apigee ? google_apigee_organization.org[0].name : null }
output "apigee_sa" { value = local.apigee ? google_service_account.apigee[0].email : null }
