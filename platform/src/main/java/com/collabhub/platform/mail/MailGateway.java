package com.collabhub.platform.mail;

/**
 * 业务模块使用的邮件发送端口。
 *
 * <p>identity 和后续 workspace 邀请只依赖这个端口，不直接依赖 SMTP 客户端。
 * 实现可以替换为本机 Mailpit、生产 SMTP 或测试替身；本端口不处理邮件模板和重试事务。
 *
 * @date 2026-12-22 08:18
 */
public interface MailGateway {

    /**
     * 发送一封邮件。
     *
     * @param message 完整邮件内容，不得包含密码或访问令牌
     * @throws RuntimeException SMTP 连接或投递失败；调用方负责保留可重试状态
     */
    void send(MailMessage message);
}
