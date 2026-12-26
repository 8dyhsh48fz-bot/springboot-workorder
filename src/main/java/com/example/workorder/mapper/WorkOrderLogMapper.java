package com.example.workorder.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.workorder.entity.WorkOrderLog;

/** 由 MybatisPlusConfig 的 @MapperScan 统一扫描注册，不再单独标 @Mapper。 */
public interface WorkOrderLogMapper extends BaseMapper<WorkOrderLog> {
}
