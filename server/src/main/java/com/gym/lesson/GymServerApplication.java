package com.gym.lesson;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 系统启动入口。
 * 本地启动：先建库并执行 db/migration/V1__init.sql，再启动本应用（连接信息见 application.yml 环境变量）。
 * @EnableScheduling：v1.5.0 起每分钟检查一次已下课的课次并自动签到（ScheduleAutoSignService）；
 * 可用环境变量 GYM_AUTO_SIGN_ENABLED=false 关闭定时触发（单测默认关闭）。
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.gym.lesson.mapper")
public class GymServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(GymServerApplication.class, args);
    }
}
