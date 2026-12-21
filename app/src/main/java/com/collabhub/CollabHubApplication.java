package com.collabhub;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.collabhub.platform.api.PageQuery;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * CollabHub 启动类。
 *
 * <p>唯一的部署单元。业务代码全部在 {@code com.collabhub.*} 的模块包里，
 * 这里只负责启动与框架装配，不放业务规则，避免启动类逐渐演变成业务模块。
 *
 * @date 2026-10-25 15:54
 */
@SpringBootApplication
public class CollabHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(CollabHubApplication.class, args);
    }

    /**
     * 注册 MyBatis-Plus 分页拦截器。
     *
     * <p>数据库类型固定为 MySQL，maxLimit 与 PageQuery 共用同一上限，即使未来某个
     * Repository 绕过 Web 参数校验，也不会执行无界分页查询。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        pagination.setMaxLimit((long) PageQuery.MAX_SIZE);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
