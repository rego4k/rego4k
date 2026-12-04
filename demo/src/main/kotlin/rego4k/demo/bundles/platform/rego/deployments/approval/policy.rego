# The approval of the deployments. The deployment pipeline sends the user, the service, the environment and the time.
package deployments.approval

import data.lib.calendar
import data.lib.roles

# The decision for the pipeline: allow the deployment if no rule denies it.
decision := {"allow": count(deny) == 0, "deny": deny}

# The service in the catalog of the platform.
service := data.deployments.approval.services[input.service]

deny contains msg if {
	not service
	msg := sprintf("the service %v is not in the catalog", [input.service])
}

deny contains msg if {
	not roles.member_of(input.user, service.owner)
	msg := sprintf("only the team %v can deploy the service %v", [service.owner, input.service])
}

deny contains msg if {
	input.environment == "production"
	some freeze in data.deployments.approval.freezes
	calendar.within_period(input.time, freeze)
	msg := sprintf("the deployments to production are frozen: %v", [freeze.reason])
}

deny contains "a deployment to production at the weekend needs a release manager" if {
	input.environment == "production"
	calendar.is_weekend(input.time)
	not roles.has_role(input.user, "release-manager")
}

deny contains "a deployment of a tier 1 service to production must start from 09:00 to 16:00 UTC" if {
	input.environment == "production"
	service.tier == 1
	not calendar.within_hours(input.time, 9, 16)
}
