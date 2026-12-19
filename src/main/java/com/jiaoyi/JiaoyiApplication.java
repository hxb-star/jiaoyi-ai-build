package com.jiaoyi;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.jiaoyi.persistence.mapper")
public class JiaoyiApplication {

    public static void main(String[] args) {
        SpringApplication.run(JiaoyiApplication.class, args);
    }
}
