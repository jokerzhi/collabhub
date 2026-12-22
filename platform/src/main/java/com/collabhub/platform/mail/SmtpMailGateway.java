package com.collabhub.platform.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * 基于 Spring SMTP 的邮件网关。
 *
 * <p>仅负责协议适配，不决定邮件内容，也不吞掉投递异常。测试环境可以通过
 * {@code app.mail.delivery-enabled=false} 禁止外部投递，避免自动化测试依赖本机端口。
 *
 * @date 2026-12-22 08:18
 */
@Component
public class SmtpMailGateway implements MailGateway {

    private static final Logger log = LoggerFactory.getLogger(SmtpMailGateway.class);

    private final JavaMailSender mailSender;
    private final String from;
    private final boolean deliveryEnabled;

    public SmtpMailGateway(JavaMailSender mailSender,
                           @Value("${app.mail.from}") String from,
                           @Value("${app.mail.delivery-enabled:true}") boolean deliveryEnabled) {
        this.mailSender = requireNonNull(mailSender);
        this.from = requireNonNull(from);
        this.deliveryEnabled = deliveryEnabled;
    }

    @Override
    public void send(MailMessage message) {
        requireNonNull(message);
        if (!deliveryEnabled) {
            log.debug("测试配置已禁用 SMTP 投递，recipient={}", message.to());
            return;
        }
        SimpleMailMessage smtpMessage = new SimpleMailMessage();
        smtpMessage.setFrom(from);
        smtpMessage.setTo(message.to());
        smtpMessage.setSubject(message.subject());
        smtpMessage.setText(message.text());
        mailSender.send(smtpMessage);
    }
}
