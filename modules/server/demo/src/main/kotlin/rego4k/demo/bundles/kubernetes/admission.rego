# A validating admission webhook for pods. The API server of Kubernetes sends an AdmissionReview as the input,
# and the webhook answers with the AdmissionReview in `review`.
package kubernetes.admission

deny contains message if {
	some container in containers
	not trusted(container.image)
	message := sprintf("container %q has the image %q from an untrusted registry", [container.name, container.image])
}

deny contains message if {
	some container in containers
	container.securityContext.privileged
	message := sprintf("container %q is privileged", [container.name])
}

deny contains message if {
	some container in containers
	not container.resources.limits.memory
	message := sprintf("container %q has no memory limit", [container.name])
}

# The containers and the init containers of the pod.
containers contains container if some container in input.request.object.spec.containers

containers contains container if some container in input.request.object.spec.initContainers

trusted(image) if {
	some registry in data.kubernetes.registries
	startswith(image, registry)
}

# The AdmissionReview response that the API server expects.
review := {
	"apiVersion": "admission.k8s.io/v1",
	"kind": "AdmissionReview",
	"response": {
		"uid": input.request.uid,
		"allowed": count(deny) == 0,
		"status": {"message": concat("; ", deny)},
	},
}
