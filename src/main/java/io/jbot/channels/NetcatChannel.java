package io.jbot.channels;

import io.jbot.bus.InboundMessage;
import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Netcat 渠道实现，允许通过 TCP 连接 (nc localhost 9999) 发送和接收消息。
 */
@Component
public class NetcatChannel implements Channel {
    private static final Logger log = LoggerFactory.getLogger(NetcatChannel.class);

    private final MessageBus messageBus;
    private final ConcurrentHashMap<String, SocketInfo> sessions = new ConcurrentHashMap<>();
    private final AtomicInteger sessionCounter = new AtomicInteger(1);

    @Value("${netcat.port:}")
    private int port;

    @Value("${netcat.enabled:false}")
    private boolean enabled;

    public NetcatChannel(MessageBus messageBus) {
        this.messageBus = messageBus;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public String getName() {
        return "netcat";
    }

    @Override
    public void send(OutboundMessage message) {
        sendToNetcat(message);
    }

    @PostConstruct
    public void init() {
        if (!enabled) {
            log.info("Netcat channel is disabled");
            return;
        }
        // 1. 启动 TCP 监听线程 (使用虚拟线程)
        Thread.ofVirtual().name("Netcat-Server").start(this::runServer);
    }

    private void runServer() {
        log.info("Starting Netcat channel on port {}", port);
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            while (!Thread.currentThread().isInterrupted()) {
                Socket clientSocket = serverSocket.accept();
                clientSocket.setTcpNoDelay(true); // 禁用 Nagle 算法，立即发送数据
                String sessionId = "nc-" + sessionCounter.getAndIncrement();
                log.info("New netcat connection: {} from {}", sessionId, clientSocket.getRemoteSocketAddress());
                
                Thread.ofVirtual().name("Netcat-Session-" + sessionId).start(() -> handleClient(sessionId, clientSocket));
            }
        } catch (IOException e) {
            log.error("Netcat Server error", e);
        }
    }

    private void handleClient(String sessionId, Socket socket) {
        try (
            PrintWriter writer = new PrintWriter(socket.getOutputStream(), true);
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()))
        ) {
            sessions.put(sessionId, new SocketInfo(socket, writer));
            
            // 欢迎语后面加一个空行，确保显示
            writer.println("\r\nWelcome to JBot Netcat Channel! (Session: " + sessionId + ")");
            writer.print("> ");
            writer.flush();

            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    writer.print("> ");
                    writer.flush();
                    continue;
                }
                
                log.info("Received Netcat message from {}: {}", sessionId, line);
                
                // 立即给用户一个反馈，防止“死机”错觉
                writer.println("\r\n[JBot is thinking...]");
                writer.println();
                writer.flush();
                
                // 发布到 Inbound 总线
                messageBus.publishInbound(new InboundMessage(
                        sessionId,
                        line,
                        "netcat"
                ));
            }
        } catch (IOException e) {
            log.debug("Netcat session {} closed", sessionId);
        } finally {
            sessions.remove(sessionId);
            try {
                socket.close();
            } catch (IOException ignored) {}
        }
    }

    private void sendToNetcat(OutboundMessage outbound) {
        String sessionId = outbound.receiver();
        SocketInfo info = sessions.get(sessionId);
        if (info != null) {
            log.info("Pushing message to netcat session {}: {}", sessionId, outbound.content());
            try {
                PrintWriter writer = info.writer();
                // 在回复前增加明显的换行，清除之前的 [Thinking...] 提示
                writer.println();
                writer.println("Bot: " + outbound.content());
                writer.println(); // 回复完也加个换行
                writer.print("> ");
                writer.flush();
            } catch (Exception e) {
                log.error("Failed to write to netcat session {}", sessionId, e);
                sessions.remove(sessionId);
            }
        } else {
            log.warn("Target session {} not found for Netcat outbound. Current sessions: {}", 
                sessionId, sessions.keySet());
        }
    }

    private record SocketInfo(Socket socket, PrintWriter writer) {}
}
