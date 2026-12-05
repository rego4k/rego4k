# query: data.test.allow
package test

allow if opa.runtime().env.MY_APP_ID == input.details.id
