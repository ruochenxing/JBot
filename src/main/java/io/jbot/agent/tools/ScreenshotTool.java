package io.jbot.agent.tools;

import dev.langchain4j.agent.tool.Tool;
import io.jbot.agent.AgentContext;
import io.jbot.bus.InboundMessage;
import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;

/**
 * 屏幕截图工具。专门负责全屏截图并发送至消息总线。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.screenshot", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ScreenshotTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(ScreenshotTool.class);

    @Autowired
    private MessageBus messageBus;

    @Tool("对当前电脑的整个屏幕进行截图（全屏截图），而不仅仅是浏览器窗口。")
    public String takeFullScreenshot() {
        try {
            // 获取全屏尺寸
            Rectangle screenRect = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            // 创建 Robot 执行截图
            Robot robot = new Robot();
            BufferedImage screenFullImage = robot.createScreenCapture(screenRect);

            String fileName = "full_screenshot_" + UUID.randomUUID().toString().substring(0, 8) + ".png";
            Path path = Paths.get(System.getProperty("java.io.tmpdir"), fileName);
            
            // 保存为图片文件
            ImageIO.write(screenFullImage, "png", path.toFile());
            log.info("Full screen screenshot saved to: {}", path);

            // 从上下文中获取真实的发送者和频道信息
            InboundMessage currentInbound = AgentContext.get();
            String sender = (currentInbound != null) ? currentInbound.sender() : "unknown";
            String channel = (currentInbound != null) ? currentInbound.channel() : "default";

            // 发送图片消息到总线
            OutboundMessage imgMsg = new OutboundMessage(
                    sender,
                    "这是一张全屏截图",
                    channel,
                    java.time.LocalDateTime.now(),
                    "image",
                    null, 
                    Map.of("localPath", path.toString())
            );
            
            messageBus.publishOutbound(imgMsg);
            
            String result = "全屏截图已成功生成并发送。";
            log.info("【工具结果】takeFullScreenshot: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Full screenshot failed", e);
            String error = "全屏截图失败: " + e.getMessage();
            log.info("【工具结果】takeFullScreenshot: {}", error);
            return error;
        }
    }
}
