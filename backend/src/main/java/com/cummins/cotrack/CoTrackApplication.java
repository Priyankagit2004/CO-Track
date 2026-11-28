
package com.cummins.cotrack;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaRepositories(
        basePackages = "com.cummins.cotrack.repo",
        considerNestedRepositories = true
)
public class CoTrackApplication {

    public static void main(String[] args) {
        SpringApplication.run(CoTrackApplication.class, args);
    }
}
