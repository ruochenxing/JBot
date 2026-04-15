package io.jbot.bus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * 核心消息总线，使用阻塞队列实现异步解耦。
 */
@Component
public class MessageBus {
    private static final Logger log = LoggerFactory.getLogger(MessageBus.class);

    private final BlockingQueue<InboundMessage> inboundQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<OutboundMessage> outboundQueue = new LinkedBlockingQueue<>();

    /**
     * 将收到的消息放入处理队列
     * xxxChannel.init
     */
    public void publishInbound(InboundMessage message) {
//        log.debug("Publishing inbound message: {}", message);
        inboundQueue.add(message);
    }

    /**
     * 阻塞并等待下一条待处理的消息
     * AgentService.startAgentLoop
     */
    public InboundMessage takeInbound() throws InterruptedException {
        return inboundQueue.take();
    }

    /**
     * 将待发送的消息放入发送队列
     */
    public void publishOutbound(OutboundMessage message) {
//        log.debug("Publishing outbound message: {}", message);
        outboundQueue.add(message);
    }

    /**
     * 阻塞并等待下一条待发送的消息
     * ChannelDispatcher.startDispatcher
     */
    public OutboundMessage takeOutbound() throws InterruptedException {
        return outboundQueue.take();
    }
}
