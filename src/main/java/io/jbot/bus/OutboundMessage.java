package io.jbot.bus;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 输出消息模型
 * @param receiver 接收者标识
 * @param content 消息内容
 * @param channel 发送渠道 (如: "feishu", "cli")
 * @param timestamp 发送时间
 * @param type 消息类型 (如: "text", "image", "audio", "video")
 * @param mediaKey 媒体文件标识 (如: image_key, file_key)
 * @param metadata 附加元数据
 */
public record OutboundMessage(
    String receiver,
    String content,
    String channel,
    LocalDateTime timestamp,
    String type,
    String mediaKey,
    Map<String, Object> metadata
) {
    public OutboundMessage(String receiver, String content, String channel) {
        this(receiver, content, channel, LocalDateTime.now(), "text", null, Map.of());
    }

    public OutboundMessage(String receiver, String content, String type, String mediaKey, String channel) {
        this(receiver, content, channel, LocalDateTime.now(), type, mediaKey, Map.of());
    }
}
