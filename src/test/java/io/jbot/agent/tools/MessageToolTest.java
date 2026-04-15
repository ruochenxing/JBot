package io.jbot.agent.tools;

import io.jbot.bus.MessageBus;
import io.jbot.bus.OutboundMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class MessageToolTest {

    @Mock
    private MessageBus messageBus;

    private MessageTool messageTool;

    @BeforeEach
    void setUp() {
        messageTool = new MessageTool(messageBus);
    }

    @Test
    void should_publish_message_to_bus() {
        String content = "Hello from Tool";
        String channel = "feishu";
        String receiver = "user_123";

        String result = messageTool.sendMessage(content, channel, receiver);
        System.out.println(result);
        assertThat(result).contains("Message successfully published");

        ArgumentCaptor<OutboundMessage> captor = ArgumentCaptor.forClass(OutboundMessage.class);
        verify(messageBus).publishOutbound(captor.capture());

        OutboundMessage captured = captor.getValue();
        System.out.println(captured.channel());
        System.out.println(captured.receiver());
        System.out.println(captured.content());
        assertThat(captured.content()).isEqualTo(content);
        assertThat(captured.channel()).isEqualTo(channel);
        assertThat(captured.receiver()).isEqualTo(receiver);
    }

    @Test
    void should_fail_if_params_missing() {
        String result = messageTool.sendMessage("", "feishu", "user");
        System.out.println(result);
        assertThat(result).contains("Error: Message content is empty");

        result = messageTool.sendMessage("hi", "", "user");
        System.out.println(result);
        assertThat(result).contains("Error: Target channel and receiver must be specified");
    }
}
