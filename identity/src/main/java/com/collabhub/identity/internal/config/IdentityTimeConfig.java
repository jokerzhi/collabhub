package com.collabhub.identity.internal.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * identity 模块的时钟配置。
 *
 * <p>生产统一使用 UTC；单元测试可替换为固定时钟，避免过期边界依赖真实等待。
 * 本配置不处理日期格式化和用户展示时区。
 *
 * @date 2026-12-22 08:18
 */
@Configuration
public class IdentityTimeConfig {

    @Bean
    public Clock identityClock() {
        return Clock.systemUTC();
    }
}
