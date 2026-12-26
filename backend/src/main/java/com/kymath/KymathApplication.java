package com.kymath;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("com.kymath.mapper")
@EnableScheduling
public class KymathApplication {

    public static void main(String[] args) {
        SpringApplication.run(KymathApplication.class, args);
    }
}
