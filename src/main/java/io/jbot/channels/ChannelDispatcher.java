package io.jbot.channels;

import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 集中式分发器：从 MessageBus 获取消息，并分发到对应的 Channel 实现中。
 */
@Component
public class ChannelDispatcher {
    private static final Logger log = LoggerFactory.getLogger(ChannelDispatcher.class);

    private final MessageBus messageBus;
    private final Map<String, Channel> channels;

    public ChannelDispatcher(MessageBus messageBus, List<Channel> channelList) {
        this.messageBus = messageBus;
        this.channels = channelList.stream()
                .filter(Channel::isEnabled)
                .collect(Collectors.toMap(Channel::getName, c -> c));
        log.info("Registered and enabled channels: {}", channels.keySet());
    }

    @PostConstruct
    public void startDispatcher() {
        Thread.ofVirtual().name("Outbound-Dispatcher").start(() -> {
            log.info("Outbound message dispatcher loop started.");
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    // 从 MessageBus 统一取出一条消息
                    OutboundMessage message = messageBus.takeOutbound();
                    
                    // 根据渠道分发
                    Channel channel = channels.get(message.channel());
                    if (channel != null) {
                        // 使用虚拟线程并发分发，防止某个 Channel 阻塞导致整体延迟
                        Thread.ofVirtual().start(() -> {
                            try {
                                channel.send(message);
                            } catch (Exception e) {
                                log.error("Error sending message to channel {}: {}", channel.getName(), e.getMessage());
                            }
                        });
                    } else {
                        log.warn("No handler found for channel: {}", message.channel());
                    }

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("Unexpected error in Outbound Dispatcher", e);
                }
            }
        });
    }
}
