package io.jbot.agent.tools;

import com.microsoft.playwright.*;
import dev.langchain4j.agent.tool.Tool;
import io.jbot.agent.PreProcessorService;
import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

/**
 * 跨平台本地浏览器控制工具 (基于 Playwright)。
 * 支持 macOS 和 Windows，允许 AI 深度操作网页元素。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.browser", name = "enabled", havingValue = "true", matchIfMissing = true)
public class LocalBrowserTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(LocalBrowserTool.class);

    @Autowired
    private MessageBus messageBus;
    
    @Autowired
    private PreProcessorService preProcessorService;

    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page currentPage;

    private synchronized void ensureBrowser() {
        if (playwright == null) {
            log.info("Initializing Playwright and launching browser...");
            playwright = Playwright.create();
            // 启动 Chromium，headless(false) 以便用户能看见操作
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                    .setHeadless(false)
                    .setArgs(List.of("--start-maximized")));
            context = browser.newContext(new Browser.NewContextOptions().setViewportSize(null));
            currentPage = context.newPage();
        }
    }

    @Tool("在本地浏览器打开指定的网址，并展示给用户。")
    public String browseTo(String url) {
        try {
            ensureBrowser();
            log.info("Navigating to: {}", url);
            currentPage.navigate(url);
            String title = currentPage.title();
            String result = String.format("已成功打开网页: [%s]。当前页面标题为: %s", url, (title == null || title.isBlank()) ? "无标题" : title);
            log.info("【工具结果】browseTo: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Failed to browse to URL", e);
            String error = "打开网页失败: " + e.getMessage();
            log.info("【工具结果】browseTo: {}", error);
            return error;
        }
    }

    @Tool("对当前浏览器窗口进行截图，并直接发送给用户。")
    public String takeScreenshot() {
        try {
            ensureBrowser();
            
            // 从上下文中获取真实的发送者和频道信息
            io.jbot.bus.InboundMessage currentInbound = io.jbot.agent.AgentContext.get();
            String sender = (currentInbound != null) ? currentInbound.sender() : "unknown";
            String channel = (currentInbound != null) ? currentInbound.channel() : "default";

            String fileName = "screenshot_" + UUID.randomUUID().toString().substring(0, 8) + ".png";
            Path path = Paths.get(System.getProperty("java.io.tmpdir"), fileName);
            
            currentPage.screenshot(new Page.ScreenshotOptions().setPath(path));
            log.info("Screenshot saved to: {}, will send to {} via {}", path, sender, channel);

            // 发送图片消息到总线
            OutboundMessage imgMsg = new OutboundMessage(
                    sender,
                    "这是一张浏览器截图",
                    channel,
                    java.time.LocalDateTime.now(),
                    "image",
                    null, 
                    java.util.Map.of("localPath", path.toString())
            );
            
            messageBus.publishOutbound(imgMsg);
            
            String result = "截图已完成，正在通过 " + channel + " 渠道推送到您的设备。";
            log.info("【工具结果】takeScreenshot: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Screenshot failed", e);
            String error = "截图失败: " + e.getMessage();
            log.info("【工具结果】takeScreenshot: {}", error);
            return error;
        }
    }

    @Tool("在当前网页上点击指定的元素。selector 可以是 CSS 选择器或文本（如 'input[type=submit]' 或 'text=搜索'）。")
    public String clickElement(String selector) {
        try {
            ensureBrowser();
            log.info("Clicking element: {}", selector);
            currentPage.click(selector);
            String result = "点击操作执行成功。";
            log.info("【工具结果】clickElement: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Click failed", e);
            String error = "点击失败: " + e.getMessage();
            log.info("【工具结果】clickElement: {}", error);
            return error;
        }
    }

    @Tool("在当前网页的输入框中输入文字。selector 是选择器，text 是要输入的内容。")
    public String typeText(String selector, String text) {
        try {
            ensureBrowser();
            log.info("Typing '{}' into: {}", text, selector);
            currentPage.fill(selector, text);
            String result = "文字输入成功。";
            log.info("【工具结果】typeText: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Type failed", e);
            String error = "输入失败: " + e.getMessage();
            log.info("【工具结果】typeText: {}", error);
            return error;
        }
    }

    @Tool("按下键盘上的某个键。例如：'Enter', 'ArrowDown', 'Escape'。")
    public String pressKey(String key) {
        try {
            ensureBrowser();
            log.info("Pressing key: {}", key);
            currentPage.press("body", key);
            String result = "按键操作已执行: " + key;
            log.info("【工具结果】pressKey: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Press key failed", e);
            String error = "按键失败: " + e.getMessage();
            log.info("【工具结果】pressKey: {}", error);
            return error;
        }
    }

    @Tool("获取当前网页的所有可见文本内容。这有助于你理解页面结构并决定下一步操作。")
    public String getPageContent() {
        try {
            ensureBrowser();
            String content = currentPage.innerText("body");
            if (content == null || content.isBlank()) {
                String res = "页面内容为空。";
                log.info("【工具结果】getPageContent: {}", res);
                return res;
            }
            String result;
            if (content.length() > 2000) {
                result = content.substring(0, 2000) + "...(内容过长已截断)";
            } else {
                result = content;
            }
            log.info("【工具结果】getPageContent (len: {}): {}", content.length(), result.length() > 100 ? result.substring(0, 100) + "..." : result);
            return result;
        } catch (Exception e) {
            log.error("Scrape failed", e);
            String error = "抓取页面内容失败: " + e.getMessage();
            log.info("【工具结果】getPageContent: {}", error);
            return error;
        }
    }

    @Tool("关闭本地浏览器。")
    public String closeBrowser() {
        cleanup();
        String result = "本地浏览器已成功关闭。";
        log.info("【工具结果】closeBrowser: {}", result);
        return result;
    }

    @PreDestroy
    public void cleanup() {
        log.info("Cleaning up browser resources...");
        try {
            if (currentPage != null) currentPage.close();
            if (context != null) context.close();
            if (browser != null) browser.close();
            if (playwright != null) playwright.close();
            
            currentPage = null;
            context = null;
            browser = null;
            playwright = null;
        } catch (Exception e) {
            log.error("Cleanup failed", e);
        }
    }
}
