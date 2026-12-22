package com.agtxx.app.module.trade;

import com.agtxx.app.support.BizNo;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 动态付款码：60 秒有效、一次性使用 */
@Component
public class PayCodeStore {

    private static final long TTL_MILLIS = 60_000L;

    private record Entry(String cardNo, long expireAt) {
    }

    private final Map<String, Entry> codes = new ConcurrentHashMap<>();

    public String issue(String cardNo) {
        cleanExpired();
        String code = BizNo.payCode();
        codes.put(code, new Entry(cardNo, System.currentTimeMillis() + TTL_MILLIS));
        return code;
    }

    /**
     * 消费付款码（一次性）。
     *
     * @return 付款码对应的卡号
     * @throws IllegalStateException 码不存在 / 已使用 / 已过期
     */
    public String consume(String code) {
        Entry entry = codes.remove(code);
        if (entry == null) {
            throw new IllegalStateException("付款码无效或已被使用");
        }
        if (System.currentTimeMillis() > entry.expireAt()) {
            throw new IllegalStateException("付款码已过期（有效期 60 秒）");
        }
        return entry.cardNo();
    }

    private void cleanExpired() {
        long now = System.currentTimeMillis();
        if (codes.size() > 5_000) {
            codes.entrySet().removeIf(e -> now > e.getValue().expireAt());
        }
    }
}