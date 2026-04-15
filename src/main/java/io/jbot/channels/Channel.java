package io.jbot.channels;

import io.jbot.bus.OutboundMessage;

/**
 * 渠道接口，所有具体的渠道（如飞书、Netcat）都需要实现此接口
 */
public interface Channel {
    /**
     * 获取渠道名称 (如 "feishu", "netcat")
     */
    String getName();

    /**
     * 发送输出消息
     */
    void send(OutboundMessage message);

    /**
     * 检查该渠道是否已启用
     */
    default boolean isEnabled() {
        return true;
    }
}
