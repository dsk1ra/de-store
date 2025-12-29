output "console_url" {
  description = "Operations console. Everything the browser calls is same-origin from here."
  value       = var.ingress_use_host_port ? "http://localhost:8080/login.html" : "check the ingress-nginx LoadBalancer address"
}

output "graphql_url" {
  value = var.ingress_use_host_port ? "http://localhost:8080/graphql" : "check the ingress-nginx LoadBalancer address"
}
