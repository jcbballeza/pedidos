locals {
  orders_ingress   = local.apigee || var.acceso_publico_temporal ? "INGRESS_TRAFFIC_ALL" : (local.edge ? "INGRESS_TRAFFIC_INTERNAL_LOAD_BALANCER" : "INGRESS_TRAFFIC_ALL")
  frontend_ingress = local.edge && !var.acceso_publico_temporal ? "INGRESS_TRAFFIC_INTERNAL_LOAD_BALANCER" : "INGRESS_TRAFFIC_ALL"
}

resource "google_cloud_run_v2_service" "orders" {
  name                = "orders"
  location            = var.region
  ingress             = local.orders_ingress
  deletion_protection = false
  depends_on          = [google_secret_manager_secret_iam_member.mongo]

  template {
    service_account                  = google_service_account.orders.email
    max_instance_request_concurrency = 20
    scaling {
      min_instance_count = 1
      max_instance_count = 10
    }
    vpc_access {
      network_interfaces {
        network    = google_compute_network.vpc.id
        subnetwork = google_compute_subnetwork.run.id
      }
      egress = "PRIVATE_RANGES_ONLY"
    }
    containers {
      image = local.placeholder
      resources {
        limits            = { cpu = "1", memory = "1Gi" }
        cpu_idle          = false
        startup_cpu_boost = true
      }
      startup_probe {
        http_get { path = "/health" }
        period_seconds    = 3
        failure_threshold = 40
      }
      env {
        name  = "GOOGLE_CLOUD_PROJECT"
        value = var.project_id
      }
      env {
        name = "MONGO_URI"
        value_source {
          secret_key_ref {
            secret  = "mongo-uri"
            version = "latest"
          }
        }
      }
    }
  }
  lifecycle { ignore_changes = [template[0].containers[0].image, client, client_version] }
}

# Relay del outbox.
resource "google_cloud_run_v2_service" "publisher" {
  name                = "publisher"
  location            = var.region
  ingress             = "INGRESS_TRAFFIC_INTERNAL_ONLY"
  deletion_protection = false
  depends_on          = [google_secret_manager_secret_iam_member.mongo]

  template {
    service_account = google_service_account.publisher.email
    scaling {
      min_instance_count = 1
      max_instance_count = 1 # una sola instancia para no publicar doble
    }
    vpc_access {
      network_interfaces {
        network    = google_compute_network.vpc.id
        subnetwork = google_compute_subnetwork.run.id
      }
      egress = "PRIVATE_RANGES_ONLY"
    }
    containers {
      image = local.placeholder
      resources {
        limits            = { cpu = "1", memory = "1Gi" }
        cpu_idle          = false
        startup_cpu_boost = true
      }
      startup_probe {
        http_get { path = "/health" }
        period_seconds    = 3
        failure_threshold = 40
      }
      # Misma imagen que orders, con el perfil relay.
      env {
        name  = "SPRING_PROFILES_ACTIVE"
        value = "relay"
      }
      env {
        name  = "TOPIC"
        value = google_pubsub_topic.events.name
      }
      env {
        name  = "GOOGLE_CLOUD_PROJECT"
        value = var.project_id
      }
      env {
        name = "MONGO_URI"
        value_source {
          secret_key_ref {
            secret  = "mongo-uri"
            version = "latest"
          }
        }
      }
    }
  }
  lifecycle { ignore_changes = [template[0].containers[0].image, client, client_version] }
}

resource "google_cloud_run_v2_service" "pos" {
  name                = "pos-adapter"
  location            = var.region
  deletion_protection = false
  depends_on          = [google_secret_manager_secret_iam_member.mongo]

  template {
    service_account = google_service_account.pos.email
    scaling { max_instance_count = 5 }
    vpc_access {
      network_interfaces {
        network    = google_compute_network.vpc.id
        subnetwork = google_compute_subnetwork.run.id
      }
      egress = "PRIVATE_RANGES_ONLY"
    }
    containers {
      image = local.placeholder
      resources {
        limits            = { cpu = "1", memory = "1Gi" }
        startup_cpu_boost = true
      }
      startup_probe {
        http_get { path = "/health" }
        period_seconds    = 3
        failure_threshold = 40
      }
      env {
        name  = "GOOGLE_CLOUD_PROJECT"
        value = var.project_id
      }
      env {
        name = "MONGO_URI"
        value_source {
          secret_key_ref {
            secret  = "mongo-uri"
            version = "latest"
          }
        }
      }
    }
  }
  lifecycle { ignore_changes = [template[0].containers[0].image, client, client_version] }
}

resource "google_cloud_run_v2_service" "notifications" {
  name                = "notifications"
  location            = var.region
  deletion_protection = false
  depends_on          = [google_secret_manager_secret_iam_member.mongo]

  template {
    service_account = google_service_account.notif.email
    scaling { max_instance_count = 5 }
    vpc_access {
      network_interfaces {
        network    = google_compute_network.vpc.id
        subnetwork = google_compute_subnetwork.run.id
      }
      egress = "PRIVATE_RANGES_ONLY"
    }
    containers {
      image = local.placeholder
      env {
        name = "MONGO_URI"
        value_source {
          secret_key_ref {
            secret  = "mongo-uri"
            version = "latest"
          }
        }
      }
    }
  }
  lifecycle { ignore_changes = [template[0].containers[0].image, client, client_version] }
}

resource "google_cloud_run_v2_service" "frontend" {
  name                = "frontend"
  location            = var.region
  ingress             = local.frontend_ingress
  deletion_protection = false

  template {
    service_account = google_service_account.frontend.email
    scaling { max_instance_count = 3 }
    containers {
      image = local.placeholder
    }
  }
  lifecycle { ignore_changes = [template[0].containers[0].image, template[0].containers[0].ports, client, client_version] }
}

resource "google_cloud_run_v2_service_iam_member" "orders_public" {
  count    = local.apigee && !var.acceso_publico_temporal ? 0 : 1
  name     = google_cloud_run_v2_service.orders.name
  location = var.region
  role     = "roles/run.invoker"
  member   = "allUsers"
}

resource "google_cloud_run_v2_service_iam_member" "frontend_public" {
  name     = google_cloud_run_v2_service.frontend.name
  location = var.region
  role     = "roles/run.invoker"
  member   = "allUsers"
}

resource "google_cloud_run_v2_service_iam_member" "consumers_only_pubsub" {
  for_each = {
    pos   = google_cloud_run_v2_service.pos.name
    notif = google_cloud_run_v2_service.notifications.name
  }
  name     = each.value
  location = var.region
  role     = "roles/run.invoker"
  member   = "serviceAccount:${google_service_account.pusher.email}"
}

output "orders_url" { value = google_cloud_run_v2_service.orders.uri }
output "frontend_url" { value = google_cloud_run_v2_service.frontend.uri }
