package com.gym.lesson;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 系统启动入口。
 * 本地启动：先建库并执行 db/migration/V1__init.sql，再启动本应用（连接信息见 application.yml 环境变量）。
 */
@SpringBootApplication
@MapperScan("com.gym.lesson.mapper")
public class GymServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(GymServerApplication.class, args);
    }
}
