# What Terraform owns: the namespace, the ingress controller and the estate itself —
# everything that is identical on kind, EKS and GKE. Creating the local cluster and
# loading images into it is deploy/up.sh, because that is the part a managed cluster
# and a container registry replace.

terraform {
  required_version = ">= 1.6"
  required_providers {
    kubernetes = {
      source  = "hashicorp/kubernetes"
      version = "~> 2.35"
    }
    helm = {
      source  = "hashicorp/helm"
      version = "~> 3.0"
    }
  }
}

provider "kubernetes" {
  config_path    = var.kubeconfig
  config_context = var.kube_context
}

provider "helm" {
  kubernetes = {
    config_path    = var.kubeconfig
    config_context = var.kube_context
  }
}

resource "kubernetes_namespace" "destore" {
  metadata {
    name = var.namespace
  }
}

resource "helm_release" "ingress_nginx" {
  name             = "ingress-nginx"
  repository       = "https://kubernetes.github.io/ingress-nginx"
  chart            = "ingress-nginx"
  version          = "4.12.1"
  namespace        = "ingress-nginx"
  create_namespace = true
  wait             = true
  timeout          = 600

  # On kind the controller binds port 80 on the node, which the cluster config maps to
  # 8080 on the host. Flip ingress_use_host_port to false and it asks for a
  # LoadBalancer instead, which is what a cloud provider hands back.
  values = [yamlencode({
    controller = {
      hostPort     = { enabled = var.ingress_use_host_port }
      service      = { type = var.ingress_use_host_port ? "ClusterIP" : "LoadBalancer" }
      nodeSelector = var.ingress_use_host_port ? { "ingress-ready" = "true" } : {}
      tolerations = var.ingress_use_host_port ? [
        { key = "node-role.kubernetes.io/control-plane", operator = "Equal", effect = "NoSchedule" }
      ] : []
    }
  })]
}

resource "helm_release" "destore" {
  name      = "destore"
  chart     = "${path.module}/../helm/destore"
  namespace = kubernetes_namespace.destore.metadata[0].name

  # An apply that returns before the saga can run is not a deployment. Twelve JVMs
  # behind nine databases and a broker take a few minutes to settle.
  wait    = true
  timeout = 1200

  set = [
    { name = "image.registry", value = var.image_registry },
    { name = "image.tag", value = var.image_tag },
  ]

  # The Ingress is rejected until the controller's admission webhook is serving.
  depends_on = [helm_release.ingress_nginx]
}
