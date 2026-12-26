package com.kymath.service;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 邮箱验证码，存储契约见系统设计 §4.3.1 与 API §8：
 * vc:email:{email} 5 分钟过期、同邮箱 60s 限发、连续错误 5 次锁定 10 分钟。
 */
@Service
public class CaptchaService {

    private static final Logger log = LoggerFactory.getLogger(CaptchaService.class);
    private static final String CODE_KEY = "vc:email:";
    private static final String RESEND_KEY = "vc:resend:";
    private static final String FAIL_KEY = "vc:fail:";
    private static final String LOCK_KEY = "vc:lock:";

    private final StringRedisTemplate redis;
    private final AppProperties props;
    private final JavaMailSender mailSender;

    public CaptchaService(StringRedisTemplate redis, AppProperties props, JavaMailSender mailSender) {
        this.redis = redis;
        this.props = props;
        this.mailSender = mailSender;
    }

    public void send(String email) {
        String resendKey = RESEND_KEY + email;
        if (Boolean.TRUE.equals(redis.hasKey(resendKey))) {
            throw new BizException(ErrorCode.CAPTCHA_TOO_FREQUENT);
        }
        String code = String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        redis.opsForValue().set(CODE_KEY + email, code, Duration.ofSeconds(props.getAuth().getCodeTtlSeconds()));
        redis.opsForValue().set(resendKey, "1", Duration.ofSeconds(props.getAuth().getCodeResendSeconds()));
        try {
            deliver(email, code);
        } catch (RuntimeException ex) {
            redis.delete(CODE_KEY + email);
            redis.delete(resendKey);
            log.error("验证码邮件发送失败 email={}", maskEmail(email), ex);
            throw new BizException(ErrorCode.MAIL_SEND_FAILED);
        }
    }

    public void verify(String email, String code) {
        if (!props.getAuth().isCaptchaEnabled()) {
            return;
        }
        String lockKey = LOCK_KEY + email;
        if (Boolean.TRUE.equals(redis.hasKey(lockKey))) {
            throw new BizException(ErrorCode.CAPTCHA_LOCKED);
        }
        String expected = redis.opsForValue().get(CODE_KEY + email);
        if (expected == null) {
            throw new BizException(ErrorCode.CAPTCHA_INVALID);
        }
        if (!expected.equals(code)) {
            recordFailure(email);
            throw new BizException(ErrorCode.CAPTCHA_INVALID);
        }
        redis.delete(CODE_KEY + email);
        redis.delete(FAIL_KEY + email);
    }

    private void recordFailure(String email) {
        String failKey = FAIL_KEY + email;
        Long fails = redis.opsForValue().increment(failKey);
        redis.expire(failKey, Duration.ofSeconds(props.getAuth().getCodeLockSeconds()));
        if (fails != null && fails >= props.getAuth().getCodeMaxFail()) {
            redis.opsForValue().set(LOCK_KEY + email, "1",
                    Duration.ofSeconds(props.getAuth().getCodeLockSeconds()));
        }
    }

    private void deliver(String email, String code) {
        if (!props.getMail().isEnabled()) {
            // 本地无 SMTP 通道时仅打印日志，生产必须置 app.mail.enabled=true
            log.warn("[DEV] 邮件通道未启用，验证码 email={} code={}（仅本地联调，生产禁止）", maskEmail(email), code);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.getMail().getFrom());
        message.setTo(email);
        message.setSubject("【数研社】邮箱验证码");
        message.setText("你的验证码是 " + code + "，5 分钟内有效。若非本人操作请忽略。");
        mailSender.send(message);
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
