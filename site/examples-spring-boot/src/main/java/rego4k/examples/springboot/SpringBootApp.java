package rego4k.examples.springboot;

import jakarta.servlet.http.HttpServlet;
import org.http4k.servlet.jakarta.HttpHandlerServlet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import rego4k.Rego;
import rego4k.bundles.Bundle;
import rego4k.caches.RegoCache;
import rego4k.engines.StandardRego;
import rego4k.re2.Re2Engine;
import rego4k.server.DecisionServer;
import rego4k.server.bundles.HostedBundles;
import rego4k.server.debugger.DebuggerModule;
import rego4k.server.docs.ApiDocs;
import rego4k.server.mounts.Mount;
import rego4k.server.opa.OpaApi;
import rego4k.server.shaking.TreeShaking;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Spring Boot application that evaluates Rego in a Spring MVC controller and mounts rego4k's
 * http4k routes below {@code /policies/*} through {@link HttpHandlerServlet}.
 */
@SpringBootApplication
public class SpringBootApp {
    public static void main(String[] args) {
        SpringApplication.run(SpringBootApp.class, args);
    }

    /**
     * Registers rego4k's {@link HostedBundles} and mounts {@link DecisionServer} as a Jakarta
     * Servlet below {@code /policies/*}.
     */
    @Configuration
    public static class RegoConfiguration {
        @Bean
        public HostedBundles hostedBundles(
            @Value("${rego4k.bundle:../examples/src/main/kotlin/rego4k/examples/policies}") String bundlePath
        ) {
            Rego rego = StandardRego.create(Re2Engine.INSTANCE, RegoCache.create(64L * 1024 * 1024, 100));
            return new HostedBundles(rego, () -> Bundle.read(Path.of(bundlePath)));
        }

        @Bean
        public ServletRegistrationBean<HttpServlet> regoRoutes(HostedBundles bundles) {
            DecisionServer server = new DecisionServer(
                next -> next,
                List.of(
                    ApiDocs.module(),
                    OpaApi.module(bundles),
                    TreeShaking.module(bundles),
                    DebuggerModule.module(bundles)
                )
            );
            HttpServlet servlet = new HttpHandlerServlet(new Mount("/policies", server));
            return new ServletRegistrationBean<>(servlet, "/policies/*");
        }
    }

    /**
     * Standard Spring MVC controller running alongside the mounted http4k routes.
     */
    @RestController
    public static class ReportsController {
        private final HostedBundles bundles;

        public ReportsController(HostedBundles bundles) {
            this.bundles = bundles;
        }

        @GetMapping("/reports")
        public Map<String, Object> reports(@RequestHeader("X-Role") String role) {
            var policy = bundles.policy(HostedBundles.DEFAULT);
            var input = rego4k.values.Value.of(Map.of(
                "method", "GET",
                "user", Map.of("roles", List.of(role))
            ));
            if (policy == null || !policy.prepare("data.authz.allow").allowed(input, policy.getData())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "forbidden");
            }
            return Map.of("reports", List.of("q1", "q2"));
        }
    }
}
