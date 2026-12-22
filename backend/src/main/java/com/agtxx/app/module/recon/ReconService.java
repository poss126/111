package com.agtxx.app.module.recon;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.ReconBatch;
import com.agtxx.app.domain.entity.ReconDiff;
import com.agtxx.app.domain.mapper.ReconBatchMapper;
import com.agtxx.app.domain.mapper.ReconDiffMapper;
import com.agtxx.app.security.AuthContext;
import com.agtxx.app.support.BizNo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 日终对账：导入渠道 CSV -> 按 channelTxnNo 逐笔匹配 -> 四类差错落 recon_diff。
 *
 *  LONG   渠道有、平台无（长款）
 *  SHORT  平台有、渠道无（短款）
 *  AMOUNT 两边都有但金额不一致
 *  STATUS 两边都有、金额一致但状态不一致
 */
@Slf4j
@Service
public class ReconService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int BATCH_SIZE = 2000;

    private final JdbcTemplate jdbc;
    private final ReconBatchMapper batchMapper;
    private final ReconDiffMapper diffMapper;

    @Value("${RECON_DIR:/data/recon}")
    private String reconDir;

    public ReconService(JdbcTemplate jdbc, ReconBatchMapper batchMapper, ReconDiffMapper diffMapper) {
        this.jdbc = jdbc;
        this.batchMapper = batchMapper;
        this.diffMapper = diffMapper;
    }

    @Transactional
    public Map<String, Object> importAndMatch(String channelCode, LocalDate bizDate) {
        if (channelCode == null || channelCode.isBlank()) {
            throw new BizException(400, "渠道编码不能为空");
        }
        if (bizDate == null) {
            throw new BizException(400, "对账日期不能为空");
        }
        String code = channelCode.trim().toUpperCase();
        String fileName = "recon_" + bizDate.format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
        Path file = Path.of(reconDir, fileName);
        if (!Files.exists(file)) {
            throw new BizException(404, "对账文件不存在：" + file);
        }

        ReconBatch existing = batchMapper.selectOne(new LambdaQueryWrapper<ReconBatch>()
                .eq(ReconBatch::getChannelCode, code)
                .eq(ReconBatch::getBizDate, bizDate));
        if (existing != null) {
            throw new BizException(409, "该渠道该日期已存在对账批次：" + existing.getBatchNo());
        }

        String batchNo = BizNo.batch();
        long start = System.currentTimeMillis();

        jdbc.execute("""
                CREATE TEMPORARY TABLE IF NOT EXISTS recon_tmp (
                    line_no        INT,
                    channel_txn_no VARCHAR(64),
                    card_no        VARCHAR(32),
                    amount_cent    BIGINT,
                    txn_type       VARCHAR(16),
                    txn_time       DATETIME,
                    status         VARCHAR(16),
                    KEY idx_tmp_txn (channel_txn_no)
                ) ENGINE=InnoDB
                """);
        jdbc.execute("TRUNCATE TABLE recon_tmp");

        int totalCount = 0;
        long totalAmount = 0L;
        try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String header = br.readLine();
            if (header == null) {
                throw new BizException(400, "对账文件为空");
            }
            List<Object[]> rows = new ArrayList<>(BATCH_SIZE);
            String line;
            int lineNo = 1;
            while ((line = br.readLine()) != null) {
                lineNo++;
                if (line.isBlank()) {
                    continue;
                }
                String[] f = line.split(",", -1);
                if (f.length < 6) {
                    continue;
                }
                long cent = new BigDecimal(f[2].trim()).movePointRight(2).longValueExact();
                rows.add(new Object[]{lineNo, f[0].trim(), f[1].trim(), cent, f[3].trim(),
                        java.sql.Timestamp.valueOf(LocalDateTime.parse(f[4].trim(), TS_FMT)), f[5].trim()});
                totalCount++;
                totalAmount += cent;
                if (rows.size() >= BATCH_SIZE) {
                    flush(rows);
                }
            }
            if (!rows.isEmpty()) {
                flush(rows);
            }
        } catch (IOException e) {
            throw new BizException(400, "读取对账文件失败：" + e.getMessage());
        }

        int amountDiff = insertAmountDiff(batchNo);
        int statusDiff = insertStatusDiff(batchNo);
        int longCount = insertLongDiff(batchNo);
        int shortCount = insertShortDiff(batchNo, bizDate);

        int diffCount = amountDiff + statusDiff + longCount + shortCount;
        int matched = Math.max(totalCount - (amountDiff + statusDiff + longCount), 0);

        ReconBatch batch = new ReconBatch();
        batch.setBatchNo(batchNo);
        batch.setChannelCode(code);
        batch.setBizDate(bizDate);
        batch.setFileName(fileName);
        batch.setTotalCount(totalCount);
        batch.setTotalAmountCent(totalAmount);
        batch.setMatchedCount(matched);
        batch.setDiffCount(diffCount);
        batch.setStatus("OPEN");
        AuthContext.CurrentUser user = AuthContext.current();
        batch.setImportedBy(user == null ? "system" : user.username());
        batch.setImportedAt(LocalDateTime.now());
        batchMapper.insert(batch);

        jdbc.execute("DROP TEMPORARY TABLE IF EXISTS recon_tmp");

        long elapsed = System.currentTimeMillis() - start;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("batchNo", batchNo);
        res.put("channelCode", code);
        res.put("bizDate", bizDate.toString());
        res.put("totalCount", totalCount);
        res.put("totalAmountCent", totalAmount);
        res.put("matchedCount", matched);
        res.put("diffCount", diffCount);
        res.put("amountDiff", amountDiff);
        res.put("statusDiff", statusDiff);
        res.put("longCount", longCount);
        res.put("shortCount", shortCount);
        res.put("matchRate", totalCount == 0 ? "0.00%"
                : String.format("%.2f%%", matched * 100.0 / totalCount));
        res.put("elapsedMillis", elapsed);
        log.info("对账完成 batch={} total={} diff={} 耗时={}ms", batchNo, totalCount, diffCount, elapsed);
        return res;
    }

    private void flush(List<Object[]> rows) {
        jdbc.batchUpdate("""
                INSERT INTO recon_tmp
                    (line_no, channel_txn_no, card_no, amount_cent, txn_type, txn_time, status)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, rows);
        rows.clear();
    }

    private int insertAmountDiff(String batchNo) {
        return jdbc.update("""
                INSERT INTO recon_diff
                    (batch_no, channel_txn_no, platform_txn_no, diff_type,
                     platform_amount_cent, channel_amount_cent, platform_status, channel_status,
                     raw_line_no, status, created_at)
                SELECT ?, t.channel_txn_no, p.txn_no, 'AMOUNT',
                       p.amount_cent, t.amount_cent, p.status, t.status, t.line_no, 'OPEN', NOW()
                FROM recon_tmp t
                JOIN card_transaction p ON p.txn_no = t.channel_txn_no
                WHERE p.amount_cent <> t.amount_cent
                """, batchNo);
    }

    private int insertStatusDiff(String batchNo) {
        return jdbc.update("""
                INSERT INTO recon_diff
                    (batch_no, channel_txn_no, platform_txn_no, diff_type,
                     platform_amount_cent, channel_amount_cent, platform_status, channel_status,
                     raw_line_no, status, created_at)
                SELECT ?, t.channel_txn_no, p.txn_no, 'STATUS',
                       p.amount_cent, t.amount_cent, p.status, t.status, t.line_no, 'OPEN', NOW()
                FROM recon_tmp t
                JOIN card_transaction p ON p.txn_no = t.channel_txn_no
                WHERE p.amount_cent = t.amount_cent AND p.status <> t.status
                """, batchNo);
    }

    private int insertLongDiff(String batchNo) {
        return jdbc.update("""
                INSERT INTO recon_diff
                    (batch_no, channel_txn_no, platform_txn_no, diff_type,
                     platform_amount_cent, channel_amount_cent, platform_status, channel_status,
                     raw_line_no, status, created_at)
                SELECT ?, t.channel_txn_no, NULL, 'LONG',
                       NULL, t.amount_cent, NULL, t.status, t.line_no, 'OPEN', NOW()
                FROM recon_tmp t
                LEFT JOIN card_transaction p ON p.txn_no = t.channel_txn_no
                WHERE p.id IS NULL
                """, batchNo);
    }

    private int insertShortDiff(String batchNo, LocalDate bizDate) {
        return jdbc.update("""
                INSERT INTO recon_diff
                    (batch_no, channel_txn_no, platform_txn_no, diff_type,
                     platform_amount_cent, channel_amount_cent, platform_status, channel_status,
                     raw_line_no, status, created_at)
                SELECT ?, NULL, p.txn_no, 'SHORT',
                       p.amount_cent, NULL, p.status, NULL, NULL, 'OPEN', NOW()
                FROM card_transaction p
                LEFT JOIN recon_tmp t ON t.channel_txn_no = p.txn_no
                WHERE p.biz_date = ? AND t.channel_txn_no IS NULL
                """, batchNo, bizDate);
    }

    @Transactional
    public void closeBatch(String batchNo) {
        ReconBatch batch = batchMapper.selectOne(new LambdaQueryWrapper<ReconBatch>()
                .eq(ReconBatch::getBatchNo, batchNo));
        if (batch == null) {
            throw new BizException(404, "批次不存在");
        }
        if ("CLOSED".equals(batch.getStatus())) {
            throw new BizException(409, "批次已封账");
        }
        ReconBatch update = new ReconBatch();
        update.setId(batch.getId());
        update.setStatus("CLOSED");
        update.setClosedAt(LocalDateTime.now());
        batchMapper.updateById(update);
    }

    public List<ReconDiff> listDiffs(String batchNo, String diffType, int limit) {
        return diffMapper.selectList(new LambdaQueryWrapper<ReconDiff>()
                .eq(batchNo != null && !batchNo.isBlank(), ReconDiff::getBatchNo, batchNo)
                .eq(diffType != null && !diffType.isBlank(), ReconDiff::getDiffType, diffType)
                .orderByAsc(ReconDiff::getId)
                .last("LIMIT " + Math.min(Math.max(limit, 1), 500)));
    }

    public List<ReconBatch> listBatches(int limit) {
        return batchMapper.selectList(new LambdaQueryWrapper<ReconBatch>()
                .orderByDesc(ReconBatch::getId)
                .last("LIMIT " + Math.min(Math.max(limit, 1), 100)));
    }

    /** 试算平衡：各科目借贷差额，正常应全部为 0 */
    public List<Map<String, Object>> trialBalance() {
        return jdbc.queryForList("""
                SELECT account_code,
                       account_name,
                       SUM(CASE WHEN dc = 'DEBIT'  THEN amount_cent ELSE 0 END) AS debit_cent,
                       SUM(CASE WHEN dc = 'CREDIT' THEN amount_cent ELSE 0 END) AS credit_cent,
                       SUM(CASE WHEN dc = 'DEBIT'  THEN amount_cent ELSE -amount_cent END) AS diff_cent
                FROM ledger_entry
                GROUP BY account_code, account_name
                ORDER BY account_code
                """);
    }
}