---
name: wechat-send
description: "使用 UI 自动化在微信中搜索并发送消息给指定联系人。"
metadata: {"jbot":{"emoji":"💬","requires":{"bins":[]}}}
---

# 微信发送消息技能

本技能指导你如何通过计算机控制工具在微信中精准发送消息。

## 操作流程

你**必须**按照以下步骤分步执行，严禁一次性合并操作：

### 1. 启动微信
使用 `executeCommand` 确保微信已在前台运行：
```bash
open -a WeChat
```

### 2. 查找搜索框并定位焦点
不要猜测输入框位置。使用 `analyzeDesktopScreen` 查找微信的“搜索框”或“搜索图标”。
- 找到坐标后，使用 `mouseClickAt` 点击该位置。
- 等待 1 秒，确保焦点已切换。

### 3. 搜索联系人
使用 `typeTextOnComputer` 输入联系人昵称（如“文件传输助手”）。
- 输入完成后，必须使用 `pressComputerKey` 按下 `ENTER`。
- 再次等待 1 秒，确保聊天窗口已成功切换。

### 4. 输入并发送消息
再次使用 `typeTextOnComputer` 输入你要发送的真实消息内容。
- 最后使用 `pressComputerKey` 按下 `ENTER` 发送。

### 5. 最终验证 (可选)
如果不确定是否成功，可以调用 `takeFullScreenshot` 截取全屏查看当前聊天界面。

## 提示
- 微信窗口如果被遮挡，`analyzeDesktopScreen` 可能无法准确定位。
- 如果搜索结果有多个重名联系人，建议先点击搜索结果中的第一个。
