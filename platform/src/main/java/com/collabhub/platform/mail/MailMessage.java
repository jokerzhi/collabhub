package com.collabhub.platform.mail;

/**
 * 平台邮件消息。
 *
 * <p>只承载纯文本邮件，业务模块因此不需要依赖 JavaMail。HTML 模板、附件和投递状态
 * 由具体邮件基础设施负责，不进入业务模块的公开契约。
 *
 * @param to 收件人邮箱，必须已规范化
 * @param subject 邮件标题
 * @param text 纯文本正文
 * @date 2026-12-22 08:18
 */
public record MailMessage(String to, String subject, String text) {
}
