package io.jbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class JBotApplication {
    public static void main(String[] args) {
        // 显式开启虚拟线程优化
        System.setProperty("spring.threads.virtual.enabled", "true");
        // 关闭无头模式以支持全屏截图 (java.awt.Robot)
        System.setProperty("java.awt.headless", "false");
        
        SpringApplication.run(JBotApplication.class, args);
    }
}
