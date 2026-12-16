# Cliente OAuth para IAP.
variable "iap_client_id" { default = "" }
variable "iap_client_secret" {
  default   = ""
  sensitive = true
}
