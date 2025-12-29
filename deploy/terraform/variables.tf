variable "kubeconfig" {
  description = "Path to the kubeconfig holding the target cluster."
  type        = string
  default     = "~/.kube/config"
}

variable "kube_context" {
  description = "Context to deploy into. kind names its context after the cluster."
  type        = string
  default     = "kind-destore"
}

variable "namespace" {
  description = "Namespace for the estate."
  type        = string
  default     = "destore"
}

variable "image_registry" {
  description = "Registry the service images come from. 'localhost' means images already loaded into the node; on EKS or GKE this is the ECR or Artifact Registry host."
  type        = string
  default     = "localhost"
}

variable "image_tag" {
  type    = string
  default = "1.0.0"
}

# kind publishes the ingress through a hostPort on the node. A managed cluster gives
# the controller a real LoadBalancer instead, which is the only line that differs.
variable "ingress_use_host_port" {
  description = "true for kind, false for EKS/GKE (provisions a LoadBalancer)."
  type        = bool
  default     = true
}
