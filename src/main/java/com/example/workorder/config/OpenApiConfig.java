package com.example.workorder.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger / OpenAPI 文档的标题信息。
 * 接口本身的说明写在各 Controller 的 @Tag / @Operation 注解上，
 * springdoc 启动时扫描注解，自动生成文档页面：
 *   http://localhost:8080/swagger-ui.html
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI workOrderOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("校园设备维修工单审批系统 API")
                        .description("报修提交 → 审核 → 指派 → 处理 → 完成，状态机校验 + 流转日志。")
                        .version("1.0.0"));
    }
}
