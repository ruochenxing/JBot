package io.jbot.agent.tools;

import dev.langchain4j.agent.tool.Tool;
import io.jbot.agent.PreProcessorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * 系统级屏幕工具，支持全屏截图和屏幕内容视觉分析。
 */
@Component
@ConditionalOnProperty(prefix = "jbot.tools.computer", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ComputerTool implements JBotTool {
    private static final Logger log = LoggerFactory.getLogger(ComputerTool.class);

    @Autowired
    private PreProcessorService preProcessorService;

    @Tool("【计算机控制】让 AI 查看当前电脑的真实桌面屏幕，并定位目标。你必须描述你想找的内容，AI 会返回目标的中心点坐标。坐标系是归一化的：左上角 (0,0)，右下角 (1000,1000)。")
    public String analyzeDesktopScreen(String targetDescription) {
        try {
            Rectangle screenRect = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            Robot robot = new Robot();
            BufferedImage screenFullImage = robot.createScreenCapture(screenRect);
            
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            ImageIO.write(screenFullImage, "png", baos);
            byte[] imageBytes = baos.toByteArray();
            
            // 构造一个极其严格的视觉提示词
            String prompt = String.format("""
                你是一个计算机视觉控制专家。
                任务：在提供的屏幕截图中，找到“%s”的位置。
                
                请遵循以下规则：
                1. 坐标系：整个屏幕宽度和高度被归一化为 0 到 1000 之间的数值。
                2. 输出格式：你必须且只能返回格式为 [x, y] 的坐标。
                3. 准确性：如果你找到了目标，返回其中心点的坐标，例如 [450, 200]。
                4. 找不到：如果无法确定位置，请简单描述你看到了什么，并说明原因。
                
                现在请开始分析，并给出 [x, y] 坐标。
                """, targetDescription);

            log.info("Analyzing desktop screen for target: {}", targetDescription);
            String result = preProcessorService.describeImage(imageBytes, prompt);
            log.info("【工具结果】analyzeDesktopScreen: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Screen analysis failed", e);
            String error = "屏幕分析失败: " + e.getMessage();
            log.info("【工具结果】analyzeDesktopScreen: {}", error);
            return error;
        }
    }


    @Tool("【计算机控制】移动真实的系统鼠标并执行左键单击。支持两种坐标格式：1. 归一化坐标 [0-1000] (推荐)；2. 真实像素坐标。")
    public String mouseClickAt(int x, int y) {
        try {
            java.awt.Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
            int finalX = x;
            int finalY = y;

            // 自动识别归一化坐标 (如果 x, y 都在 0-1000 之间，且屏幕分辨率远大于此)
            if (x <= 1000 && y <= 1000) {
                finalX = (int) (x * screenSize.width / 1000.0);
                finalY = (int) (y * screenSize.height / 1000.0);
                log.info("Converting normalized coordinates ({}, {}) to pixels ({}, {})", x, y, finalX, finalY);
            }

            Robot robot = new Robot();
            robot.mouseMove(finalX, finalY);
            robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
            log.info("Mouse clicked at pixel position ({}, {})", finalX, finalY);
            String result = "已在坐标 (" + finalX + ", " + finalY + ") 处执行点击。";
            log.info("【工具结果】mouseClickAt: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Mouse click failed", e);
            String error = "鼠标点击失败: " + e.getMessage();
            log.info("【工具结果】mouseClickAt: {}", error);
            return error;
        }
    }

    @Tool("【计算机控制】模拟真实键盘输入指定的文字内容（支持中英文，通过系统剪贴板实现）。")
    public String typeTextOnComputer(String text) {
        try {
            java.awt.datatransfer.StringSelection stringSelection = new java.awt.datatransfer.StringSelection(text);
            java.awt.datatransfer.Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            clipboard.setContents(stringSelection, stringSelection);

            Robot robot = new Robot();
            // Mac 使用 Command(Meta) 键，Windows 使用 Ctrl 键
            int modifier = System.getProperty("os.name").toLowerCase().contains("mac")
                    ? java.awt.event.KeyEvent.VK_META
                    : java.awt.event.KeyEvent.VK_CONTROL;

            robot.keyPress(modifier);
            robot.keyPress(java.awt.event.KeyEvent.VK_V);
            robot.keyRelease(java.awt.event.KeyEvent.VK_V);
            robot.keyRelease(modifier);

            log.info("Typed text on computer via clipboard: {}", text);
            String result = "已成功模拟键盘输入文字: " + text;
            log.info("【工具结果】typeTextOnComputer: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Keyboard typing failed", e);
            String error = "键盘输入失败: " + e.getMessage();
            log.info("【工具结果】typeTextOnComputer: {}", error);
            return error;
        }
    }

    @Tool("【计算机控制】模拟按下特定的系统键盘按键。支持的 keyName 包括: 'ENTER', 'TAB', 'ESCAPE', 'SPACE', 'BACKSPACE'。")
    public String pressComputerKey(String keyName) {
        try {
            Robot robot = new Robot();
            int keyCode;
            switch (keyName.toUpperCase()) {
                case "ENTER": keyCode = java.awt.event.KeyEvent.VK_ENTER; break;
                case "TAB": keyCode = java.awt.event.KeyEvent.VK_TAB; break;
                case "ESCAPE": keyCode = java.awt.event.KeyEvent.VK_ESCAPE; break;
                case "SPACE": keyCode = java.awt.event.KeyEvent.VK_SPACE; break;
                case "BACKSPACE": keyCode = java.awt.event.KeyEvent.VK_BACK_SPACE; break;
                default:
                    String msg = "未支持的按键名称: " + keyName;
                    log.info("【工具结果】pressComputerKey: {}", msg);
                    return msg;
            }
            robot.keyPress(keyCode);
            robot.keyRelease(keyCode);
            log.info("Pressed computer key: {}", keyName);
            String result = "已成功按下按键: " + keyName;
            log.info("【工具结果】pressComputerKey: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Key press failed", e);
            String error = "按键失败: " + e.getMessage();
            log.info("【工具结果】pressComputerKey: {}", error);
            return error;
        }
    }

}
