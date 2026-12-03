# Kubernetes admission

A validating admission webhook. The API server sends an AdmissionReview of a pod. The policy refuses a pod with an image from an untrusted registry, a privileged container, or a container with no memory limit.
