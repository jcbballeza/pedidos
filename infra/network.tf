# Red para llegar a Atlas por Private Service Connect.
resource "google_compute_network" "vpc" {
  name                    = "pedidos-vpc"
  auto_create_subnetworks = false
  depends_on              = [google_project_service.extra]
}

resource "google_compute_subnetwork" "run" {
  name          = "pedidos-run"
  network       = google_compute_network.vpc.id
  region        = var.region
  ip_cidr_range = "10.10.0.0/24"
}

output "vpc" { value = google_compute_network.vpc.name }
output "subnet" { value = google_compute_subnetwork.run.name }
