package com.jiaoyi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class JiaoyiApplication {

    public static void main(String[] args) {
        SpringApplication.run(JiaoyiApplication.class, args);
    }
}
