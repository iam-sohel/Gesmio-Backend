package com.gesmio.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class GesmioApplication {

    public static void main(String[] args) {
        SpringApplication.run(GesmioApplication.class, args);
    }

}
