The API gateway sends a request to `api/authz/decision`. Alice has the role `viewer`, which permits `GET` on `/reports/*`. The policy **allows** the request, and the audit record has no token.
