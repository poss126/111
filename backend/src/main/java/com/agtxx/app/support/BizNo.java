package com.agtxx.app.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/** 业务单号生成：前缀 + 时间戳 + 4 位随机 + 3 位自增，保证同毫秒并发不撞号 */
public final class BizNo {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final AtomicInteger SEQ = new AtomicInteger();

    private BizNo() {
    }

    public static String recharge() {
        return gen("R");
    }

    public static String order() {
        return gen("O");
    }

    public static String refund() {
        return gen("F");
    }

    public static String txn() {
        return gen("T");
    }

    public static String voucher() {
        return gen("V");
    }

    public static String batch() {
        return gen("B");
    }

    public static String payCode() {
        return String.valueOf(100000L + ThreadLocalRandom.current().nextInt(900000));
    }

    private static String gen(String prefix) {
        int seq = Math.floorMod(SEQ.incrementAndGet(), 1000);
        int rnd = ThreadLocalRandom.current().nextInt(10000);
        return prefix + LocalDateTime.now().format(FMT) + String.format("%04d%03d", rnd, seq);
    }

    public static LocalDate today() {
        return LocalDate.now();
    }
}