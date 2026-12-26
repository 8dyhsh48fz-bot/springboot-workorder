package com.example.workorder.enums;

import com.baomidou.mybatisplus.annotation.EnumValue;

public enum Priority {
    LOW(1, "低"),
    NORMAL(2, "一般"),
    HIGH(3, "高"),
    URGENT(4, "紧急");

    @EnumValue
    private final int code;
    private final String desc;

    Priority(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }
}
