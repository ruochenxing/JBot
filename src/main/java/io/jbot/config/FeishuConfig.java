package io.jbot.config;

import com.lark.oapi.Client;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 飞书 SDK 配置。
 */
@Configuration
public class FeishuConfig {

    @Value("${feishu.app-id:}")
    private String appId;

    @Value("${feishu.app-secret:}")
    private String appSecret;

    // FeishuChannel.client使用
    @Bean
    public Client feishuClient() {
        return Client.newBuilder(appId, appSecret).build();
    }
}
