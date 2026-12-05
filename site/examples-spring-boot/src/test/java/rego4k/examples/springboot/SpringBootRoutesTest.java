package rego4k.examples.springboot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that Spring MVC controllers and mounted rego4k http4k routes work side by side in a
 * live Spring Boot servlet container.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SpringBootRoutesTest {
    @Autowired
    private TestRestTemplate rest;

    @Test
    void springControllerEvaluatesPolicyDirectly() {
        HttpHeaders viewer = new HttpHeaders();
        viewer.add("X-Role", "viewer");
        ResponseEntity<String> allowed = rest.exchange("/reports", HttpMethod.GET, new HttpEntity<>(viewer), String.class);
        assertEquals(HttpStatus.OK, allowed.getStatusCode());
        assertNotNull(allowed.getBody());
        assertTrue(allowed.getBody().contains("q1"));

        HttpHeaders guest = new HttpHeaders();
        guest.add("X-Role", "guest");
        ResponseEntity<String> denied = rest.exchange("/reports", HttpMethod.GET, new HttpEntity<>(guest), String.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
    }

    @Test
    void mountedOpaApiEvaluatesPolicies() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"input\":{\"method\":\"GET\",\"user\":{\"roles\":[\"viewer\"]}}}";
        ResponseEntity<String> response = rest.postForEntity(
            "/policies/v1/data/authz/allow",
            new HttpEntity<>(body, headers),
            String.class
        );
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("\"result\":true"));
    }

    @Test
    void mountedDocsDebuggerAndShakingServePagesAndJson() {
        ResponseEntity<String> docs = rest.getForEntity("/policies/openapi", String.class);
        assertEquals(HttpStatus.OK, docs.getStatusCode());
        assertNotNull(docs.getBody());
        assertTrue(docs.getBody().contains("/v1/data"));

        ResponseEntity<String> debugger = rest.getForEntity("/policies/debugger/?bundle=default", String.class);
        assertEquals(HttpStatus.OK, debugger.getStatusCode());
        assertNotNull(debugger.getBody());
        assertTrue(debugger.getBody().contains("authz.rego"));

        ResponseEntity<String> shaking = rest.getForEntity("/policies/v1/shaking?entrypoint=authz/allow", String.class);
        assertEquals(HttpStatus.OK, shaking.getStatusCode());
        assertNotNull(shaking.getBody());
        assertTrue(shaking.getBody().contains("authz"));
    }
}
