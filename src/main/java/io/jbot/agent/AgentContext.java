package io.jbot.agent;

import io.jbot.bus.InboundMessage;

/**
 * 线程局部上下文，用于在工具调用中获取当前请求的信息。
 */
public class AgentContext {
    private static final ThreadLocal<InboundMessage> currentInbound = new ThreadLocal<>();

    public static void set(InboundMessage inbound) {
        currentInbound.set(inbound);
    }

    public static InboundMessage get() {
        return currentInbound.get();
    }

    public static void clear() {
        currentInbound.remove();
    }
}
