package com.trustdesk;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

import java.util.Arrays;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TrustDeskApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(TrustDeskApplication.class);
        // `--eval` runs the evaluation suite once and exits, without starting the web server.
        if (Arrays.asList(args).contains("--eval")) {
            app.setWebApplicationType(WebApplicationType.NONE);
        }
        app.run(args);
    }
}
