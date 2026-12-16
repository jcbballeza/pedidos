terraform {
  required_version = ">= 1.6"
  required_providers {
    google = { source = "hashicorp/google", version = "~> 6.0" }
  }
  # terraform init -backend-config="bucket=$PROJECT_ID-tfstate"
  backend "gcs" {
    prefix = "pedidos"
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
}

variable "project_id" {}
variable "region" { default = "us-central1" }
variable "github_repo" { description = "usuario/pedidos" }
variable "alert_email" {}

# Fase 2. Con los valores por defecto solo se crea la fase 1.
variable "domain" {
  description = "Dominio para el balanceador: crea api.<domain> y ops.<domain>. Vacío = sin balanceador."
  default     = ""
}
variable "enable_apigee" {
  description = "Crea una organización de evaluación de Apigee delante de orders. Requiere domain."
  default     = false
}
variable "apigee_analytics_region" { default = "us-central1" }
variable "iap_members" {
  description = "Quién entra al frontend de operación por IAP, p. ej. [\"user:tu_correo@gmail.com\"]"
  type        = list(string)
  default     = []
}

data "google_project" "this" {}

locals {
  placeholder  = "us-docker.pkg.dev/cloudrun/container/hello"
  pubsub_agent = "serviceAccount:service-${data.google_project.this.number}@gcp-sa-pubsub.iam.gserviceaccount.com"
  edge         = var.domain != ""
  apigee       = var.enable_apigee && local.edge
  api_host     = "api.${var.domain}"
  ops_host     = "ops.${var.domain}"
}

resource "google_project_service" "extra" {
  for_each = toset(concat(["compute.googleapis.com", "bigquery.googleapis.com", "iap.googleapis.com"],
  var.enable_apigee ? ["apigee.googleapis.com"] : []))
  service            = each.value
  disable_on_destroy = false
}

resource "google_artifact_registry_repository" "repo" {
  repository_id = "pedidos"
  location      = var.region
  format        = "DOCKER"
}

# Mientras el dominio no funciona, deja orders y el frontend abiertos por su URL run.app.
variable "acceso_publico_temporal" { default = false }
