package com.example.workorder.config;

import com.example.workorder.enums.Priority;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * RabbitMQ 拓扑配置（仅在 {@code app.mq.enabled=true} 时生效）：
 * <ol>
 *   <li>异步通知队列：{@code workorder.notify.queue}</li>
 *   <li>SLA 延迟队列 + 死信交换机（DLX）：按优先级拆成 4 条定长 TTL 队列，
 *       避免单队列 per-message TTL 产生“低优先级长消息堵住高优先级短消息”的队头阻塞。</li>
 * </ol>
 */
@Configuration
@ConditionalOnProperty(name = "app.mq.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String NOTIFY_EXCHANGE = "workorder.notify.exchange";
    public static final String NOTIFY_QUEUE = "workorder.notify.queue";
    public static final String NOTIFY_ROUTING_KEY = "workorder.notify";

    public static final String SLA_DELAY_EXCHANGE = "workorder.sla.delay.exchange";
    public static final String SLA_DLX_EXCHANGE = "workorder.sla.dlx.exchange";
    public static final String SLA_DLX_QUEUE = "workorder.sla.dlx.queue";
    public static final String SLA_TIMEOUT_ROUTING_KEY = "workorder.sla.timeout";

    public static String delayQueueName(Priority priority) {
        return "workorder.sla.delay." + priority.name().toLowerCase();
    }

    public static String delayRoutingKey(Priority priority) {
        return "workorder.sla.delay." + priority.name().toLowerCase();
    }

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public Declarables workOrderRabbitTopology(AppProperties properties) {
        List<Declarable> list = new ArrayList<>();

        DirectExchange notifyExchange = new DirectExchange(NOTIFY_EXCHANGE, true, false);
        Queue notifyQueue = QueueBuilder.durable(NOTIFY_QUEUE).build();
        list.add(notifyExchange);
        list.add(notifyQueue);
        list.add(BindingBuilder.bind(notifyQueue).to(notifyExchange).with(NOTIFY_ROUTING_KEY));

        DirectExchange delayExchange = new DirectExchange(SLA_DELAY_EXCHANGE, true, false);
        DirectExchange dlxExchange = new DirectExchange(SLA_DLX_EXCHANGE, true, false);
        Queue dlxQueue = QueueBuilder.durable(SLA_DLX_QUEUE).build();
        list.add(delayExchange);
        list.add(dlxExchange);
        list.add(dlxQueue);
        list.add(BindingBuilder.bind(dlxQueue).to(dlxExchange).with(SLA_TIMEOUT_ROUTING_KEY));

        for (Priority priority : Priority.values()) {
            long ttlMillis = resolveTtlMillis(properties.getSla(), priority);
            Queue delayQueue = QueueBuilder.durable(delayQueueName(priority))
                    .withArgument("x-message-ttl", ttlMillis)
                    .withArgument("x-dead-letter-exchange", SLA_DLX_EXCHANGE)
                    .withArgument("x-dead-letter-routing-key", SLA_TIMEOUT_ROUTING_KEY)
                    .build();
            Binding binding = BindingBuilder.bind(delayQueue)
                    .to(delayExchange)
                    .with(delayRoutingKey(priority));
            list.add(delayQueue);
            list.add(binding);
        }

        return new Declarables(list);
    }

    private long resolveTtlMillis(AppProperties.Sla sla, Priority priority) {
        long seconds = switch (priority) {
            case URGENT -> sla.getUrgentSeconds();
            case HIGH -> sla.getHighSeconds();
            case NORMAL -> sla.getNormalSeconds();
            case LOW -> sla.getLowSeconds();
        };
        return Math.max(seconds, 1L) * 1000L;
    }
}
