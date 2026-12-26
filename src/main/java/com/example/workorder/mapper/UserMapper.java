package com.example.workorder.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.workorder.entity.User;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<User> {
}
