package com.example.workorder.config;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.databind.jsontype.PolymorphicTypeValidator;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;

/**
 * 缓存配置。
 *
 * <p>业务代码只写 Spring Cache 注解（@Cacheable / @CacheEvict），
 * 底层用哪种缓存由配置决定，代码不用改：
 * <ul>
 *   <li>默认 {@code spring.cache.type=caffeine}：本地 Caffeine 缓存
 *       （10 分钟 TTL、最多 1000 条，见 application.yml），
 *       没有装 Redis 的机器也能直接跑通；</li>
 *   <li>{@code redis} profile（application-redis.yml）：切到 Redis，
 *       多个实例部署时共用同一份缓存，配置见下面的 redisCacheManager。</li>
 * </ul>
 *
 * <p>缓存名（相当于 Redis 里 key 的前缀）统一放这里当常量，
 * Service 里的注解引用常量，避免手写字符串打错字、失效时对不上。
 */
@Configuration
@EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)
public class CacheConfig {

    /** 工单详情缓存：key 是工单 id，一条工单一份缓存。 */
    public static final String WORK_ORDER_DETAIL = "workOrderDetail";

    /** 工单列表（分页）缓存：key 由分页和筛选条件拼成，见 WorkOrderServiceImpl.buildPageCacheKey。 */
    public static final String WORK_ORDER_LIST = "workOrderList";

    /**
     * Redis 模式的缓存管理器，只在 {@code spring.cache.type=redis} 时创建；
     * 默认本地缓存模式下不创建这个 Bean，Spring Boot 自动配置 Caffeine 管理器。
     *
     * <ul>
     *   <li>值用 JSON 序列化（见 {@link #redisValueSerializer()}），
     *       在 redis-cli 里可读、可排查；不用默认 JDK 二进制序列化。</li>
     *   <li>TTL 10 分钟：就算某次写操作忘了失效缓存，旧数据最多脏 10 分钟。</li>
     *   <li>{@code disableCachingNullValues}：不缓存空结果，避免查不到的 id
     *       被空值占住、后来建了也查不到。</li>
     *   <li>{@code transactionAware}：缓存失效动作等事务提交后再执行，
     *       避免事务回滚了缓存却已经清掉（或反过来读到未提交数据）。</li>
     *   <li>批量清缓存用 SCAN 而不是 KEYS：KEYS 会阻塞 Redis 单线程，
     *       数据量大时拖垮整个实例；SCAN 分批遍历不阻塞。</li>
     * </ul>
     */
    @Bean
    @ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis")
    public RedisCacheManager redisCacheManager(RedisConnectionFactory connectionFactory) {
        RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(10))
                .disableCachingNullValues()
                .serializeKeysWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(redisValueSerializer()));
        return RedisCacheManager.builder(
                        RedisCacheWriter.nonLockingRedisCacheWriter(
                                connectionFactory, BatchStrategies.scan(1000)))
                .cacheDefaults(config)
                .transactionAware()
                .build();
    }

    /**
     * Redis 值序列化器。提取成包级可见静态方法，供单元测试直接验证
     * WorkOrder / PageResult 的序列化往返，不需要启动 Redis。
     */
    static GenericJackson2JsonRedisSerializer redisValueSerializer() {
        return new GenericJackson2JsonRedisSerializer(redisObjectMapper());
    }

    /**
     * 缓存专用 ObjectMapper：
     * <ul>
     *   <li>注册 JavaTimeModule：LocalDateTime 按 ISO 字符串存，
     *       不注册会直接序列化报错或存成时间戳数组；</li>
     *   <li>关 WRITE_DATES_AS_TIMESTAMPS：时间存可读字符串；</li>
     *   <li>关 FAIL_ON_UNKNOWN_PROPERTIES：以后实体加字段，
     *       旧缓存 JSON 里没有/多出字段也不会反序列化崩溃；</li>
     *   <li>activateDefaultTyping(NON_FINAL)：JSON 里带 @class 类型标记，
     *       取出来能还原成 WorkOrder / PageResult 而不是 Map；
     *       类型校验器只放行本项目与 java.util 的子类型，
     *       防止缓存被污染时反序列化出任意类。</li>
     * </ul>
     */
    static ObjectMapper redisObjectMapper() {
        PolymorphicTypeValidator typeValidator = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.example.workorder.")
                .allowIfSubType("java.util.")
                .allowIfSubTypeIsArray()
                .build();
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        mapper.activateDefaultTyping(typeValidator,
                ObjectMapper.DefaultTyping.NON_FINAL, JsonTypeInfo.As.PROPERTY);
        return mapper;
    }
}
