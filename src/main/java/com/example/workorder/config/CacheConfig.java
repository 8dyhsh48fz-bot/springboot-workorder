package com.example.workorder.config;

import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;

/**
 * 缓存配置。
 *
 * <p>思路：业务代码只写 Spring Cache 注解（@Cacheable / @CacheEvict），
 * 底层到底用本地内存还是 Redis，由配置决定，代码不用改：
 * <ul>
 *   <li>默认 {@code spring.cache.type=simple}：本地内存缓存（ConcurrentMapCache），
 *       没有装 Redis 的机器也能直接跑通，适合本地学习和单机演示；</li>
 *   <li>{@code redis} profile（application-redis.yml）：切到 Redis，
 *       多个实例部署时大家共用同一份缓存。</li>
 * </ul>
 *
 * <p>缓存名（相当于 Redis 里 key 的前缀）统一放这里当常量，
 * Service 里的注解引用常量，避免手写字符串打错字、失效时对不上。
 */
@Configuration
@EnableCaching
public class CacheConfig {

    /** 工单详情缓存：key 是工单 id，一条工单一份缓存。 */
    public static final String WORK_ORDER_DETAIL = "workOrderDetail";

    /** 工单列表（分页）缓存：key 由分页和筛选条件拼成，见 WorkOrderServiceImpl.pageList。 */
    public static final String WORK_ORDER_LIST = "workOrderList";

    /**
     * 只在 redis profile 下生效的定制：把 Redis 里存的值序列化成 JSON。
     *
     * <p>为什么不用默认的 JDK 序列化：存进去是一串看不懂的二进制，
     * 在 redis-cli 里没法排查，而且要求实体类实现 Serializable。
     * JSON 可读、跨语言；GenericJackson2JsonRedisSerializer 会在 JSON 里
     * 带上类型信息（@class），取出来能还原成 WorkOrder / Page 对象。
     *
     * <p>TTL 设 10 分钟：就算某次写操作忘了失效缓存，旧数据最多脏 10 分钟，
     * 算是给缓存一致性兜个底。simple 本地缓存没有 TTL，靠写操作主动失效。
     */
    @Bean
    @ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis")
    public RedisCacheManagerBuilderCustomizer redisCacheManagerBuilderCustomizer() {
        return builder -> builder.cacheDefaults(
                RedisCacheConfiguration.defaultCacheConfig()
                        .entryTtl(Duration.ofMinutes(10))
                        .serializeKeysWith(RedisSerializationContext.SerializationPair
                                .fromSerializer(new StringRedisSerializer()))
                        .serializeValuesWith(RedisSerializationContext.SerializationPair
                                .fromSerializer(new GenericJackson2JsonRedisSerializer())));
    }
}
