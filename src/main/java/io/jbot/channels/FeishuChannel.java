package io.jbot.channels;

import com.lark.oapi.Client;
import com.lark.oapi.core.utils.Jsons;
import com.lark.oapi.event.EventDispatcher;
import com.lark.oapi.service.im.ImService;
import com.lark.oapi.service.im.v1.model.*;
import io.jbot.bus.InboundMessage;
import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.lang.Thread;
import java.util.Map;

/**
 * 飞书渠道实现，处理 WebSocket 连接和消息收发。
 */
@Component
public class FeishuChannel implements Channel {
    private static final Logger log = LoggerFactory.getLogger(FeishuChannel.class);

    private final Client client;
    private final MessageBus messageBus;

    @Value("${feishu.app-id:}")
    private String appId;

    @Value("${feishu.app-secret:}")
    private String appSecret;

    @Value("${feishu.enabled:false}")
    private boolean enabled;

    public FeishuChannel(Client client, MessageBus messageBus) {
        this.client = client;
        this.messageBus = messageBus;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public String getName() {
        return "feishu";
    }

    @Override
    public void send(OutboundMessage message) {
        try {
            // 如果是图片消息且没有 mediaKey，但有本地路径，先上传
            if ("image".equals(message.type()) && message.mediaKey() == null && message.metadata().containsKey("localPath")) {
                String localPath = (String) message.metadata().get("localPath");
                log.info("Uploading local image to Feishu: {}", localPath);
                String imageKey = uploadImage(localPath);
                if (imageKey != null) {
                    message = new OutboundMessage(
                            message.receiver(),
                            message.content(),
                            message.channel(),
                            message.timestamp(),
                            "image",
                            imageKey,
                            message.metadata()
                    );
                } else {
                    log.error("Failed to upload image, falling back to text message.");
                    message = new OutboundMessage(message.receiver(), "[图片发送失败] " + message.content(), message.channel());
                }
            }
            sendFeishuMessage(message);
        } catch (Exception e) {
            log.error("Failed to send feishu message", e);
        }
    }

    private String uploadImage(String filePath) throws Exception {
        java.io.File file = new java.io.File(filePath);
        if (!file.exists()) {
            log.error("Image file not found: {}", filePath);
            return null;
        }

        CreateImageReq req = CreateImageReq.newBuilder()
                .createImageReqBody(CreateImageReqBody.newBuilder()
                        .imageType("message")
                        .image(file)
                        .build())
                .build();

        CreateImageResp resp = client.im().v1().image().create(req);
        if (resp.success()) {
            return resp.getData().getImageKey();
        } else {
            log.error("Failed to upload image to Feishu: code={}, msg={}", resp.getCode(), resp.getMsg());
            return null;
        }
    }

    @PostConstruct
    public void init() {
        if (!enabled) {
            log.info("Feishu channel is disabled");
            return;
        }
        if (appId.isEmpty() || appSecret.isEmpty()) {
            log.warn("Feishu credentials not configured, skipping WebSocket initialization.");
            return;
        }

        EventDispatcher dispatcher = EventDispatcher.newBuilder("", "")
                .onP2MessageReceiveV1(new ImService.P2MessageReceiveV1Handler() {
                    @Override
                    public void handle(P2MessageReceiveV1 event) {
                        String msgId = event.getEvent().getMessage().getMessageId();
                        String msgType = event.getEvent().getMessage().getMessageType();
                        String content = event.getEvent().getMessage().getContent();
                        String senderId = event.getEvent().getSender().getSenderId().getOpenId();
                        Map<String, Object> body = Jsons.DEFAULT.fromJson(content, Map.class);
                        String text = "";
                        String mediaKey = null;
                        byte[] rawData = null;
                        String fileName = null;

                        try {
                            switch (msgType) {
                                case "text":
                                    text = (String) body.get("text");
                                    break;
                                case "image":
                                    mediaKey = (String) body.get("image_key");
                                    text = "[图片]";
                                    ResourceData rdImg = downloadResource(msgId, mediaKey, "image");
                                    if (rdImg != null) {
                                        rawData = rdImg.data();
                                        fileName = rdImg.fileName();
                                    }
                                    break;
                                case "audio":
                                    mediaKey = (String) body.get("file_key");
                                    text = "[语音]";
                                    ResourceData rdAudio = downloadResource(msgId, mediaKey, "file");
                                    if (rdAudio != null) {
                                        rawData = rdAudio.data();
                                        fileName = rdAudio.fileName();
                                    }
                                    break;
                                case "video":
                                    mediaKey = (String) body.get("file_key");
                                    text = "[视频]";
                                    ResourceData rdVideo = downloadResource(msgId, mediaKey, "file");
                                    if (rdVideo != null) {
                                        rawData = rdVideo.data();
                                        fileName = rdVideo.fileName();
                                    }
                                    break;
                                case "file":
                                    mediaKey = (String) body.get("file_key");
                                    text = "[文件]";
                                    ResourceData rdFile = downloadResource(msgId, mediaKey, "file");
                                    if (rdFile != null) {
                                        rawData = rdFile.data();
                                        fileName = rdFile.fileName();
                                    }
                                    break;
                                case "post":
                                    // 富文本消息，包含多行 and 多种元素（文本、图片、@等）
                                    StringBuilder sb = new StringBuilder();
                                    java.util.List<java.util.List<Map<String, Object>>> contentList = (java.util.List<java.util.List<Map<String, Object>>>) body.get("content");
                                    if (contentList != null) {
                                        for (java.util.List<Map<String, Object>> row : contentList) {
                                            for (Map<String, Object> element : row) {
                                                String tag = (String) element.get("tag");
                                                if ("text".equals(tag)) {
                                                    sb.append((String) element.get("text"));
                                                } else if ("img".equals(tag) && mediaKey == null) {
                                                    // 记录第一个图片
                                                    mediaKey = (String) element.get("image_key");
                                                }
                                            }
                                        }
                                    }
                                    text = sb.toString();
                                    if (mediaKey != null) {
                                        ResourceData rdPost = downloadResource(msgId, mediaKey, "image");
                                        if (rdPost != null) {
                                            rawData = rdPost.data();
                                            fileName = rdPost.fileName();
                                        }
                                    }
                                    break;
                                default:
                                    text = "[未支持的消息类型: " + msgType + "]";
                            }
                        } catch (Exception e) {
                            log.error("Failed to process media content for message {}", msgId, e);
                        }
                        Map<String, Object> metadata = fileName != null ? Map.of("fileName", fileName) : Map.of();

                        // 发布到 Inbound 总线
                        messageBus.publishInbound(new InboundMessage(
                                senderId,
                                text,
                                msgType,
                                mediaKey,
                                rawData,
                                "feishu",
                                java.time.LocalDateTime.now(),
                                metadata
                        ));
                    }
                })
                .onP2MessageReadV1(new ImService.P2MessageReadV1Handler() {
                    @Override
                    public void handle(P2MessageReadV1 event) {
                    }
                })
                .build();

        Thread.ofVirtual().name("Feishu-WS").start(() -> {
            try {
                com.lark.oapi.ws.Client wsClient = new com.lark.oapi.ws.Client.Builder(appId, appSecret)
                        .eventHandler(dispatcher)
                        .build();
                log.info("Starting Feishu WebSocket client...");
                wsClient.start();
            } catch (Exception e) {
                log.error("Failed to start Feishu WebSocket client", e);
            }
        });
    }

    private record ResourceData(byte[] data, String fileName) {}

    private ResourceData downloadResource(String messageId, String fileKey, String type) throws Exception {
        log.info("Downloading Feishu resource: {} (type: {}) from message: {}", fileKey, type, messageId);

        GetMessageResourceReq req = GetMessageResourceReq.newBuilder()
                .messageId(messageId)
                .fileKey(fileKey)
                .type(type)
                .build();

        GetMessageResourceResp resp = client.im().v1().messageResource().get(req);
        if (resp.success()) {
            String fileName = resp.getFileName();
            log.info("Feishu resource downloaded successfully, messageId: {}, fileKey: {}, type: {}, filename: {}", messageId, fileKey, type, fileName);
            return new ResourceData(resp.getRawResponse().getBody(), fileName);
        } else {
            log.error("Failed to download Feishu resource: {}, code: {}, msg: {}", 
                resp.getRequestId(), resp.getCode(), resp.getMsg());
            return null;
        }
    }

    private void sendFeishuMessage(OutboundMessage outbound) throws Exception {
//        log.info("Sending Feishu {} message to {}: {}", outbound.type(), outbound.receiver(), outbound.content());

        String msgType = outbound.type();
        String contentJson;

        switch (msgType) {
            case "image":
                contentJson = Jsons.DEFAULT.toJson(Map.of("image_key", outbound.mediaKey()));
                break;
            case "audio":
            case "video":
            case "file":
                contentJson = Jsons.DEFAULT.toJson(Map.of("file_key", outbound.mediaKey()));
                break;
            default:
                msgType = "text";
                contentJson = Jsons.DEFAULT.toJson(Map.of("text", outbound.content()));
        }

        CreateMessageReq req = CreateMessageReq.newBuilder()
                .receiveIdType("open_id")
                .createMessageReqBody(com.lark.oapi.service.im.v1.model.CreateMessageReqBody.newBuilder()
                        .receiveId(outbound.receiver())
                        .msgType(msgType)
                        .content(contentJson)
                        .build())
                .build();

        CreateMessageResp resp = client.im().v1().message().create(req);
        if (!resp.success()) {
            log.error("Failed to send Feishu message: {}, code: {}, msg: {}", 
                resp.getRequestId(), resp.getCode(), resp.getCode());
        }
    }
}
