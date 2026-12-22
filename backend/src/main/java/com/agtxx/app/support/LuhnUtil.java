package com.agtxx.app.support;

import java.util.concurrent.ThreadLocalRandom;

/** 银行卡号 Luhn 校验与生成（16 位） */
public final class LuhnUtil {

    private LuhnUtil() {
    }

    public static boolean valid(String cardNo) {
        if (cardNo == null || !cardNo.matches("\\d{16}")) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = cardNo.length() - 1; i >= 0; i--) {
            int d = cardNo.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    /** 生成 16 位、62 开头、通过 Luhn 的卡号 */
    public static String generate() {
        StringBuilder sb = new StringBuilder("62");
        for (int i = 0; i < 13; i++) {
            sb.append(ThreadLocalRandom.current().nextInt(10));
        }
        sb.append(checkDigit(sb.toString()));
        return sb.toString();
    }

    private static int checkDigit(String first15) {
        int sum = 0;
        boolean doubleIt = true;
        for (int i = first15.length() - 1; i >= 0; i--) {
            int d = first15.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return (10 - sum % 10) % 10;
    }
}