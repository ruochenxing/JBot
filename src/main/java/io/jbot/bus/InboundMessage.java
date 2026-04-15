package io.jbot.bus;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 输入消息模型
 * @param sender 消息发送者标识
 * @param content 消息内容
 * @param msgType 消息类型 (如: "text", "image", "audio", "video")
 * @param mediaKey 媒体文件标识 (如: image_key, file_key)
 * @param rawData 原始文件数据 (下载后的字节数组)
 * @param channel 来源渠道 (如: "feishu", "cli")
 * @param timestamp 接收时间
 * @param metadata 附加元数据
 */
public record InboundMessage(
    String sender,
    String content,
    String msgType,
    String mediaKey,
    byte[] rawData,
    String channel,
    LocalDateTime timestamp,
    Map<String, Object> metadata
) {
    public InboundMessage(String sender, String content, String channel) {
        this(sender, content, "text", null, null, channel, LocalDateTime.now(), Map.of());
    }

    public InboundMessage(String sender, String content, String msgType, String mediaKey, String channel) {
        this(sender, content, msgType, mediaKey, null, channel, LocalDateTime.now(), Map.of());
    }

    public InboundMessage(String sender, String content, String msgType, String mediaKey, byte[] rawData, String channel) {
        this(sender, content, msgType, mediaKey, rawData, channel, LocalDateTime.now(), Map.of());
    }
}
