package com.collabhub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CI 测试环境配置契约，防止测试 application.yml 遮蔽主配置后缺少必需密钥。
 *
 * @date 2026-12-21 16:17
 */
class TestConfigurationContractTest {

    @Test
    void testClasspathLoadsCommonJwtSigningSecret() throws Exception {
        ClassPathResource resource = new ClassPathResource("application.yml");
        var sources = new YamlPropertySourceLoader().load("application", resource);
        String secret = (String) sources.get(0).getProperty("app.security.jwt.secret");

        assertThat(secret)
                .as("测试类路径不得用只有 profile 的 application.yml 遮蔽主公共配置")
                .hasSizeGreaterThanOrEqualTo(32);
    }
}
