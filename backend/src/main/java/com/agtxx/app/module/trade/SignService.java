package com.agtxx.app.module.trade;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.SigningKey;
import com.agtxx.app.domain.mapper.SigningKeyMapper;
import com.agtxx.app.security.FixSwitch;
import com.agtxx.app.support.HmacUtil;
import com.agtxx.app.support.NonceGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 签名校验。
 *
 * 报文规范：X-Channel-Sign / X-Term-Sign: version=v2,t=1733628000,nonce=8f3c1d...,v1=<hex>
 * canonical = merchantId|terminalId|orderNo|amountCent|timestamp|nonce（终端）
 * canonical = channelCode|rechargeNo|channelTxnNo|amountCent|status|timestamp|nonce（渠道）
 *
 * vuln（V5）：只判断 header 非空，不验算法/密钥/报文。
 * fixed（V5）：版本存在 → 时间窗 ≤300s → nonce 未用 → 常量时间比签 → 再交给业务校验金额。
 */
@Slf4j
@Service
public class SignService {

    private static final long TIME_WINDOW_SECONDS = 300;

    private final SigningKeyMapper signingKeyMapper;
    private final NonceGuard nonceGuard;
    private final FixSwitch fix;

    public SignService(SigningKeyMapper signingKeyMapper, NonceGuard nonceGuard, FixSwitch fix) {
        this.signingKeyMapper = signingKeyMapper;
        this.nonceGuard = nonceGuard;
        this.fix = fix;
    }

    public record SignParts(String version, long timestamp, String nonce, String signature) {
    }

    public static SignParts parse(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Map<String, String> kv = new HashMap<>();
        for (String seg : header.split(",")) {
            int idx = seg.indexOf('=');
            if (idx > 0) {
                kv.put(seg.substring(0, idx).trim(), seg.substring(idx + 1).trim());
            }
        }
        String version = kv.getOrDefault("version", "");
        String t = kv.getOrDefault("t", "");
        String nonce = kv.getOrDefault("nonce", "");
        // 兼容 v1=<hex> 的签名键，也接受 sign=<hex>
        String sig = kv.containsKey("v1") ? kv.get("v1") : kv.getOrDefault("sign", "");
        long ts;
        try {
            ts = Long.parseLong(t);
        } catch (NumberFormatException e) {
            ts = -1;
        }
        return new SignParts(version, ts, nonce, sig);
    }

    /**
     * 校验渠道回调签名。
     *
     * @param channelCode 渠道编码
     * @param header      X-Channel-Sign 原始值
     * @param canonical   业务方拼好的规范化字符串（不含 t 与 nonce）
     * @param vulnId      传 "V5" 以区分漏洞开关
     */
    public void verifyChannel(String channelCode, String header, String canonical, String vulnId) {
        SignParts parts = parse(header);
        if (!fix.on(vulnId)) {
            // ---- 漏洞形态：只要有非空 sign 就放行 ----
            if (parts == null || parts.signature() == null || parts.signature().isEmpty()) {
                throw new BizException(401, "验签失败");
            }
            return;
        }
        // ---- 修复形态 ----
        if (parts == null || parts.version() == null || parts.version().isBlank()
                || parts.signature() == null || parts.signature().isBlank()) {
            throw new BizException(401, "验签失败：签名头缺失");
        }
        long now = Instant.now().getEpochSecond();
        if (parts.timestamp() <= 0 || Math.abs(now - parts.timestamp()) > TIME_WINDOW_SECONDS) {
            throw new BizException(401, "验签失败：时间戳超出 300 秒窗口");
        }
        if (!nonceGuard.tryUse("channel:" + channelCode, parts.nonce())) {
            throw new BizException(401, "验签失败：nonce 已使用（疑似重放）");
        }
        String secret = resolveSecret("CHANNEL", channelCode, parts.version());
        String canonicalFull = canonical + "|" + parts.timestamp() + "|" + parts.nonce();
        String expected = HmacUtil.hmacSha256Hex(secret, canonicalFull);
        if (!HmacUtil.constantTimeEquals(expected, parts.signature())) {
            throw new BizException(401, "验签失败：签名不匹配");
        }
    }

    /** 校验终端签名（商户被扫/主扫请求） */
    public void verifyTerminal(Long terminalId, String terminalNo, String header, String canonical, String vulnId) {
        SignParts parts = parse(header);
        if (!fix.on(vulnId)) {
            if (parts == null || parts.signature() == null || parts.signature().isEmpty()) {
                throw new BizException(401, "终端验签失败");
            }
            return;
        }
        if (parts == null || parts.version() == null || parts.version().isBlank()
                || parts.signature() == null || parts.signature().isBlank()) {
            throw new BizException(401, "终端验签失败：签名头缺失");
        }
        long now = Instant.now().getEpochSecond();
        if (parts.timestamp() <= 0 || Math.abs(now - parts.timestamp()) > TIME_WINDOW_SECONDS) {
            throw new BizException(401, "终端验签失败：时间戳超窗");
        }
        if (!nonceGuard.tryUse("terminal:" + terminalNo, parts.nonce())) {
            throw new BizException(401, "终端验签失败：nonce 重复");
        }
        String secret = resolveSecret("TERMINAL", String.valueOf(terminalId), parts.version());
        String canonicalFull = canonical + "|" + parts.timestamp() + "|" + parts.nonce();
        String expected = HmacUtil.hmacSha256Hex(secret, canonicalFull);
        if (!HmacUtil.constantTimeEquals(expected, parts.signature())) {
            throw new BizException(401, "终端验签失败：签名不匹配");
        }
    }

    /**
     * 取密钥：要求该版本 ACTIVE，或处于 GRACE 且未过双活截止时间。
     * 版本不存在 / 已 REVOKED 一律拒绝。
     */
    private String resolveSecret(String ownerType, String ownerKey, String version) {
        SigningKey key;
        if ("CHANNEL".equals(ownerType)) {
            var channel = signingKeyMapper.selectOne(new LambdaQueryWrapper<SigningKey>()
                    .eq(SigningKey::getOwnerType, "CHANNEL")
                    .eq(SigningKey::getApiKey, ownerKey)
                    .eq(SigningKey::getKeyVersion, version)
                    .last("LIMIT 1"));
            key = channel;
        } else {
            key = signingKeyMapper.selectOne(new LambdaQueryWrapper<SigningKey>()
                    .eq(SigningKey::getOwnerType, "TERMINAL")
                    .eq(SigningKey::getOwnerId, Long.valueOf(ownerKey))
                    .eq(SigningKey::getKeyVersion, version)
                    .last("LIMIT 1"));
        }
        if (key == null) {
            throw new BizException(401, "验签失败：密钥版本不存在");
        }
        boolean usable = "ACTIVE".equals(key.getStatus())
                || ("GRACE".equals(key.getStatus())
                    && key.getGraceUntil() != null
                    && key.getGraceUntil().isAfter(LocalDateTime.now()));
        if (!usable) {
            throw new BizException(401, "验签失败：密钥已失效（" + key.getStatus() + "）");
        }
        return key.getSecretCipher();
    }
}