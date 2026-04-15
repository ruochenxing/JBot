package io.jbot.agent.tools;

import dev.langchain4j.agent.tool.Tool;
import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 消息发送工具。允许 Agent 主动向用户或频道发送消息。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.message", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MessageTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(MessageTool.class);

    private final MessageBus messageBus;

    public MessageTool(MessageBus messageBus) {
        this.messageBus = messageBus;
    }

    @Tool("向用户发送消息。当你需要主动沟通或回复信息时使用此工具。")
    public String sendMessage(String content, String channel, String receiver) {
        if (content == null || content.isEmpty()) {
            String error = "Error: Message content is empty.";
            log.info("【工具结果】sendMessage: {}", error);
            return error;
        }
        if (channel == null || channel.isEmpty() || receiver == null || receiver.isEmpty()) {
            String error = "Error: Target channel and receiver must be specified.";
            log.info("【工具结果】sendMessage: {}", error);
            return error;
        }

        log.info("【工具调用】Tool sending message to {}:{}: {}", channel, receiver, content);

        try {
            OutboundMessage msg = new OutboundMessage(receiver, content, channel);
            messageBus.publishOutbound(msg);
            String result = "Message successfully published to bus for delivery to " + channel + ":" + receiver;
            log.info("【工具结果】sendMessage: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Failed to send message via tool", e);
            String error = "Error sending message: " + e.getMessage();
            log.info("【工具结果】sendMessage: {}", error);
            return error;
        }
    }
}
