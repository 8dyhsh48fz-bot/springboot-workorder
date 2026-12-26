package com.example.workorder.dto;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.List;

/**
 * 不可变分页结果，替代直接缓存/返回 MyBatis-Plus 的 {@link Page}。
 *
 * <p>为什么不用 Page：Page 字段多、带内部状态，JSON 序列化往返容易丢类型；
 * 这个 record 只有五个字段，结构稳定，缓存和接口返回都用它。
 *
 * <p>{@code @JsonTypeInfo}：record 是 final 类，Redis 序列化器的默认类型
 * 机制（NON_FINAL）不会给它写类型标记，反序列化时就还原不回本类；
 * 显式标注后 JSON 里会带 {@code @class}，能无损往返。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, property = "@class")
public record PageResult<T>(long current, long size, long total, long pages, List<T> records) {

    public static <T> PageResult<T> from(Page<T> page) {
        return new PageResult<>(
                page.getCurrent(),
                page.getSize(),
                page.getTotal(),
                page.getPages(),
                page.getRecords());
    }
}
